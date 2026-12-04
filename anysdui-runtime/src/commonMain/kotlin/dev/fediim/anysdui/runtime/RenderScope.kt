package dev.fediim.anysdui.runtime

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.DefaultShadowColor
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.A2uiMetadata
import dev.fediim.anysdui.protocol.FunctionInvocation
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.protocol.ReservedKeyFault
import dev.fediim.anysdui.protocol.reservedKeyFault
import dev.fediim.anysdui.protocol.unescapeReservedKeys
import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.BorderSpec
import dev.fediim.anysdui.validation.BrushSpec
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.CheckResult
import dev.fediim.anysdui.validation.CheckScope
import dev.fediim.anysdui.validation.CheckSeverity
import dev.fediim.anysdui.validation.ChecksEvaluator
import dev.fediim.anysdui.validation.ColorSpec
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.DimenSpec
import dev.fediim.anysdui.validation.EffectiveComponentNode
import dev.fediim.anysdui.validation.ElevationSpec
import dev.fediim.anysdui.validation.EvalContext
import dev.fediim.anysdui.validation.EvaluationFailure
import dev.fediim.anysdui.validation.EvaluationFailureKind
import dev.fediim.anysdui.validation.ExpressionEvaluator
import dev.fediim.anysdui.validation.ExpressionFunctions
import dev.fediim.anysdui.validation.MAX_ECHOED_CYCLE_IDS
import dev.fediim.anysdui.validation.ModifierOp
import dev.fediim.anysdui.validation.ModifierOrder
import dev.fediim.anysdui.validation.RegexStepBudget
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ShapeSpec
import dev.fediim.anysdui.validation.TextStyleSpec
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.decimalOrNull
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.isUsableWeight
import dev.fediim.anysdui.validation.isZeroWeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The enclosing Compose `ColumnScope` of the container currently rendering its children, or null
 * outside one.
 *
 * A layout container provides its own scope here and `null` for the layout locals it clears, so a
 * `null` value means the parent is not that layout. Not every container clears all three, so do not
 * assume at most one is non-null.
 */
public val LocalColumnScope: ProvidableCompositionLocal<ColumnScope?> = staticCompositionLocalOf {
    null
}

/** The enclosing Compose `RowScope`, or null outside a row; see [LocalColumnScope]. */
public val LocalRowScope: ProvidableCompositionLocal<RowScope?> = staticCompositionLocalOf { null }

/** The enclosing Compose `BoxScope`, or null outside a box; see [LocalColumnScope]. */
public val LocalBoxScope: ProvidableCompositionLocal<BoxScope?> = staticCompositionLocalOf { null }

/**
 * The scope of the component being rendered: for the surface's root and a child rendered through
 * [RenderScope.RenderChild] or [RenderScope.RenderChildren] outside a template, the scope its
 * placement made for it, a copy of the scope it was rendered through; for a template row's
 * component, the row's item scope; inside the content of [RenderScope.WithActionInterceptor] or
 * [RenderScope.WithTheme], the intercepted or themed scope; null outside a surface.
 *
 * [Invariant] It is the same instance the renderer of that component receives as its `scope`
 * argument. Inside the content of [RenderScope.WithActionInterceptor] or [RenderScope.WithTheme] it
 * is the scope handed to the content, not the `scope` argument of the component that called it.
 */
public val LocalRenderScope: ProvidableCompositionLocal<RenderScope?> = staticCompositionLocalOf {
    null
}

/**
 * The properties of an effective node: a node's [own] properties over the theme's [themed] ones,
 * with `modifier` replaced by the concatenated [modifier] ops.
 *
 * [Invariant] A lookup costs two map reads and copies nothing, so resolving a node costs the same
 * whatever the number of its properties; the merged entries are built once, and only when the map
 * is walked or compared. [Invariant] The walked entries end with `modifier`, also when a theme
 * property holds that key.
 */
private class LayeredProps(
    private val own: Map<String, JsonElement>,
    private val themed: Map<String, JsonElement>,
    private val modifier: JsonElement?,
) : AbstractMap<String, JsonElement>() {
    override fun get(key: String): JsonElement? =
        if (key == "modifier") modifier else own[key] ?: themed[key]

    override fun containsKey(key: String): Boolean = get(key) != null

    override val entries: Set<Map.Entry<String, JsonElement>> by
        lazy(LazyThreadSafetyMode.PUBLICATION) {
            val merged = LinkedHashMap(themed)
            for ((key, value) in own) merged[key] = value
            merged.remove("modifier")
            if (modifier != null) merged["modifier"] = modifier
            merged.entries
        }
}

/**
 * CompositionLocal exposing the active component node identifier during rendering.
 *
 * [Invariant] Provided automatically by `SduiSurface`, `CompositeCatalogRenderer`, and
 * `RenderScope.RenderChildren`. [Invariant] Null outside of an active SDUI component rendering
 * subtree.
 */
public val LocalComponentId: ProvidableCompositionLocal<String?> = staticCompositionLocalOf { null }

/**
 * Ids on the render path from the surface root to the current node, in order;
 * [RenderScope.RenderChildren] and [RenderScope.RenderChild] use it to stop reference cycles and to
 * cap the render depth.
 *
 * [Invariant] Seeded with the root id by [RenderRoot]; empty outside a surface.
 */
internal val LocalRenderAncestors = staticCompositionLocalOf<Set<String>> { emptySet() }

/**
 * The resolved `accessibility.description` as given, kept beside what [RenderScope.modifier]
 * speaks: with a label it is joined into `contentDescription`, so this key is the only place it
 * stands alone. No accessibility service reads it.
 */
internal val A2uiAccessibilityDescription =
    SemanticsPropertyKey<String>("A2uiAccessibilityDescription")

/**
 * What a render fallback drew for the component [componentId]: [state] is `unknown-type` or
 * `cyclic`.
 *
 * [Invariant] Carried as semantics by the zero-size default placeholders, so a test reads the
 * fallback from the rendered tree.
 */
internal data class RenderFallback(val componentId: String, val state: String)

/** The [RenderFallback] a default placeholder carries; it has no accessibility meaning. */
internal val A2uiRenderFallback = SemanticsPropertyKey<RenderFallback>("A2uiRenderFallback")

/**
 * The modifier ops applied on the render path down to one placed component.
 *
 * [above] is what the components above it applied; [own] is what its own `RenderScope.modifier`
 * calls applied so far. [Invariant] [own] is snapshot state: a component placed below reads it, so
 * it is composed again when this component's count changes. [count] is the same number as a plain
 * field, which `modifier` reads so that its own write does not invalidate the composable that calls
 * it. [Invariant] A `modifier` call that the budget cut calls [awaitRoom], and is composed again
 * whenever a call of this component gives ops back (it leaves the composition, or its list gets
 * shorter): a call that is composed before another one gives back would otherwise stay cut until
 * its next composition.
 */
internal class PathModifierOps(val above: Int) {
    var count: Int = 0
        private set

    private val ownState = mutableIntStateOf(0)
    val own: Int
        get() = ownState.intValue

    // How many times ops were given back, as a plain field and as the state a cut call reads: the
    // writer reads the plain field, so that giving back does not make it a reader.
    private var givenBack = 0
    private val givenBackState = mutableIntStateOf(0)

    /**
     * Makes the composable that is being composed a reader of the ops this component gives back.
     */
    fun awaitRoom() {
        givenBackState.intValue
    }

    fun add(delta: Int) {
        count += delta
        // Always: a composition that was abandoned after a write leaves the state behind the plain
        // field, and an equal write notifies nobody.
        ownState.intValue = count
        if (delta < 0) givenBackState.intValue = ++givenBack
    }
}

/**
 * The [PathModifierOps] of the component being rendered; null outside a placement of `RenderScope`.
 */
internal val LocalPathModifierOps = staticCompositionLocalOf<PathModifierOps?> { null }

/**
 * The most rules of one `checks` array that are evaluated; a longer array fails the component
 * unevaluated.
 */
internal const val MAX_CHECKS = 32

/**
 * The default unknown-component placeholder's text; the agent's name and id are cut by [echoedId].
 */
internal fun unknownComponentText(node: ComponentNode): String =
    "Unknown component: ${echoedId(node.component)} (id: ${echoedId(node.id)})"

/** The default missing-component placeholder's text; the agent's id is cut by [echoedId]. */
internal fun missingComponentText(id: String, message: String): String =
    "Error component id=${echoedId(id)}: $message"

/** The default error placeholder's text; the agent's name and id are cut by [echoedId]. */
internal fun errorComponentText(node: ComponentNode, exception: Throwable): String =
    "Error rendering component: ${echoedId(node.component)} (id=${echoedId(node.id)})\n${exception.message}"

/**
 * Provides access to UI state, dynamic property resolution, child rendering, and standard UI error
 * fallback handlers.
 *
 * [Invariant] Data bindings resolve through the internal per-path render read
 * (`SurfaceState.observePointer`), so a composable recomposes only when a write may have changed a
 * path it read. Call the resolving helpers ([resolveValue], [string], [evaluateChecks],
 * [resolveEffectiveNode] and the rest) in composition or in a UI event handler on the composing
 * thread; a scope is not thread-safe. [SideEffects] Resolving a property, a check or an action that
 * binds a function the renderer does not implement can send one `callAgentFunction` through the
 * surface's host (see [resolveValue]).
 */
public class RenderScope
internal constructor(
    /** The surface state this scope reads and writes; supplied by the host's render path. */
    public val state: SurfaceState,
    internal val renderer: CatalogRenderer,
    internal val resourceResolver: ResourceResolver? = null,
    /** The data-model path prefix of the enclosing template item, or null outside a template. */
    public val pathPrefix: String? = null,
    internal val index: Int? = null,
    internal val unknownComponent: (@Composable (ComponentNode) -> Unit)? = null,
    internal val errorComponent: (@Composable (ComponentNode, Throwable) -> Unit)? = null,
    internal val budget: RenderBudget = RenderBudget(SurfaceHost.MAX_RENDERED_COMPONENTS),
    internal val missingComponent: (@Composable (id: String, message: String) -> Unit)? = null,
    /** Interceptors installed around this scope's components, innermost first. */
    internal val actionInterceptors: List<ActionInterceptor> = emptyList(),
    /**
     * The surface's loading slot, passed the id of the component that is not ready or has not
     * arrived.
     */
    internal val loadingComponent: (@Composable (componentId: String) -> Unit)? = null,
    /**
     * Whose agent-call bindings the reads through this scope are: shared with every scope derived
     * from this one, and a slot of its own for a placement's scope ([placedFor]) and a template
     * row's.
     */
    internal val readerSlot: ReaderSlot = ReaderSlot(),
    /**
     * Non-null for the scope of an inert leaving subtree (RFC-0006 §6.5): the frozen data root
     * every read through it uses, and the interaction sources of its own. It refuses writes and
     * actions and calls the agent never.
     */
    internal val leaving: LeavingFrame? = null,
    /**
     * Non-null under [WithTheme]: the theme laid over the surface's for this scope's components,
     * shared with every scope derived from this one.
     */
    internal val themeLayer: ThemeLayer? = null,
    /**
     * Non-null only on the scope [WithTheme] hands to its content: the scope the calling node was
     * placed under.
     *
     * [Invariant] Never passed to a derived scope. [Invariant] [RenderChildren] resolves its node
     * with it, so the wrapper's theme never applies to the calling node's own slot.
     */
    internal val callerScope: RenderScope? = null,
) : CheckScope {
    /** The frozen data root of a leaving scope, or null for a live one. */
    internal val leavingData: JsonElement?
        get() = leaving?.root

    /**
     * The theme this scope's components resolve against: the surface's, with the [WithTheme] layers
     * around this scope merged over it.
     *
     * [Invariant] Motion is always the surface's. [Invariant] It is merged when read, so a later
     * `setTheme` or `updateTheme` of the surface shows inside a wrapper. [Invariant] It is the same
     * instance while the surface's theme is the same instance: one merge per theme change for the
     * whole subtree.
     */
    public val theme: ThemeSpec?
        get() = themeLayer?.over(state.theme) ?: state.theme

    /**
     * Whether this scope is the one of a child that is leaving its list (RFC-0006 §6.5): its writes
     * and actions are refused, it reads frozen data and sends nothing. A component that opens a
     * window of its own (a dialog, a sheet, a menu) must not open it while this is true: the window
     * is outside the copy's inert modifiers.
     */
    @AnysduiInternalApi
    public val isLeaving: Boolean
        get() = leaving != null

    /**
     * The data-model path a bound path names in this scope. Inside a template row a relative path
     * (one that does not start with `/`) is under the row's item, and the empty path is the item
     * itself; an absolute path, `/global/...` included, names the data model's root, as A2UI
     * resolves it. Outside a row every path is unchanged.
     *
     * [Invariant] `@index` is not a data-model path: a read resolves it to the row's index, while
     * this returns it appended like any other segment. [Anti-Pattern] Do not write to the data
     * model with the result: use [writeScoped], which refuses the paths a component must not store
     * to. This is for naming where a scoped write landed.
     */
    public fun resolveScopedPath(relativePath: String): String {
        if (pathPrefix == null || relativePath.startsWith("/")) return relativePath
        val cleanPrefix = pathPrefix.removeSuffix("/")
        // An empty relative path is the scope's own item, e.g. the current element of a template
        // list.
        return if (relativePath.isEmpty()) cleanPrefix else "$cleanPrefix/$relativePath"
    }

    /**
     * Writes [value] into the surface's data model at [path], resolved as this scope resolves a
     * bound path for reading: inside a template row a relative path is under the row's item and an
     * absolute path (`/global/...` included) is the data model's root; outside a row, unchanged.
     *
     * [Invariant] Returns false and writes nothing for a path that is not a place a component may
     * store a value: the empty path (the whole data model, or the whole item inside a row) and `/`
     * (the whole data model) and `@index` (the row's index, which only reads). Two tests refuse
     * `@index`: the path as written, after any number of leading slashes (so `//@index` is refused
     * although it decodes to the key `""` then `@index`), and the path as the data model decodes it
     * ([DataModel.decodePointer]), so `@index/` and `/@index/` are refused too; a read of those two
     * spellings still takes the data key `@index`. None of these refusals reports a diagnostic. An
     * agent chooses the path, so a component passes it here unchecked. [Invariant] Returns false
     * and writes nothing from a leaving child's scope, whatever the path (RFC-0006 §6.5).
     * [Invariant] `/global` has no special meaning: it is the root key `global` in and out of a
     * row, and a write to it replaces the whole value. [Invariant] Also returns false, writes
     * nothing and reports one diagnostic when the data model refuses the write
     * ([DataModel.trySet]): a path through a string, number or boolean, a non-canonical index under
     * a list, a write that would add more than 100 000 list items or create an item above index 10
     * 000, a resolved pointer of more than 50 segments, or a value that would nest the data model
     * deeper than 50 levels. [Invariant] After a true return, a read of the same [path] through
     * [resolveValue] in this scope returns [value]; a JSON null removes an object member or nulls a
     * list slot, as [DataModel.set] does. [Anti-Pattern] Never call during composition; only from a
     * component's own user-edit handler.
     */
    public fun writeScoped(path: String, value: JsonElement): Boolean =
        writeScopedBounded(path, value, maxEncodedBytes = null)

    /**
     * [writeScoped] for a writer the host does not trust to stay small: the write is also refused
     * when the data model would be over [maxEncodedBytes] bytes as compact JSON, which defaults to
     * the host's [SurfaceHostLimits.maxDataModelBytes] (none when the host sets no limit).
     *
     * [Invariant] Every refusal of [writeScoped] applies. A write that pads a list (an index above
     * the list's size) is not refused here; a caller that must refuse it checks first. A refused
     * write reports one diagnostic and changes nothing. [Invariant] Like [DataModel.trySet] with a
     * ceiling, a model already over it can only be shrunk.
     */
    @AnysduiInternalApi
    public fun writeScopedBounded(
        path: String,
        value: JsonElement,
        maxEncodedBytes: Int? = state.host?.limits?.maxDataModelBytes,
    ): Boolean {
        if (leavingData != null) return false
        if (path.isEmpty() || path == "/" || path.trimStart('/') == "@index") return false
        // The data model decodes more leniently than the checks above read: `@index/` is the
        // segment `@index` (#669).
        val segments = DataModel.decodePointer(path)
        if (segments.isEmpty() || segments == listOf("@index")) return false
        val refused =
            state.dataModel.trySet(resolveScopedPath(path), value, maxEncodedBytes) ?: return true
        SduiDiagnostics.report("AnySDUI: write refused: $refused")
        return false
    }

    /**
     * Returns a new RenderScope nested under the given path prefix.
     *
     * [Invariant] The result counts its placements against this scope's render budget.
     */
    internal fun withPrefix(prefix: String): RenderScope {
        val cleanPrefix = prefix.removeSuffix("/")
        val combinedPrefix =
            if (pathPrefix != null) {
                val parentPrefix = pathPrefix.removeSuffix("/")
                val childRelative =
                    if (cleanPrefix.startsWith("/")) cleanPrefix else "/$cleanPrefix"
                parentPrefix + childRelative
            } else {
                cleanPrefix
            }
        return RenderScope(
            state,
            renderer,
            resourceResolver,
            combinedPrefix,
            index,
            unknownComponent,
            errorComponent,
            budget,
            missingComponent,
            actionInterceptors,
            loadingComponent,
            readerSlot,
            leaving,
            themeLayer,
        )
    }

    /**
     * Returns a new RenderScope with an updated iteration index and optional path prefix.
     *
     * [Invariant] The result counts its placements against this scope's render budget.
     */
    public fun withIndex(newIndex: Int, prefix: String? = null): RenderScope {
        val newPrefix = prefix?.let { withPrefix(it).pathPrefix } ?: pathPrefix
        return RenderScope(
            state,
            renderer,
            resourceResolver,
            newPrefix,
            newIndex,
            unknownComponent,
            errorComponent,
            budget,
            missingComponent,
            actionInterceptors,
            loadingComponent,
            readerSlot,
            leaving,
            themeLayer,
        )
    }

    /**
     * Returns the scope of one template row: its `pathPrefix` is exactly [itemPath], the row's
     * already resolved item path, and its index is [index].
     *
     * Unlike [withIndex], [itemPath] is not nested under this scope's own prefix: a list inside a
     * row resolves its path in the row's scope first, so nesting it again would repeat the row's
     * prefix. [Invariant] The result counts its placements against this scope's render budget.
     */
    internal fun withItem(
        index: Int,
        itemPath: String,
        readerSlot: ReaderSlot = this.readerSlot,
    ): RenderScope =
        RenderScope(
            state,
            renderer,
            resourceResolver,
            itemPath,
            index,
            unknownComponent,
            errorComponent,
            budget,
            missingComponent,
            actionInterceptors,
            loadingComponent,
            readerSlot,
            leaving,
            themeLayer,
        )

    /**
     * This scope for the placement that renders [node] at this position in the composition: a copy
     * with a reader slot of its own, the same instance for as long as the placement is composed
     * with this scope.
     *
     * [Invariant] An agent-call binding read through the result, or through a scope that shares its
     * slot (one made from it with [withPrefix], [withIndex], [WithActionInterceptor] or
     * [WithTheme]; not a template row's), at any time (in the placement's pass, in a later
     * recomposition of a part of it, in a subcomposition, or when an action is invoked) is claimed
     * by the reader in the slot. [Invariant] Each pass of the placement puts its reader into the
     * slot: one object for as long as the placement renders the same node object. The surface keeps
     * the node object of a component that is sent again with equal properties
     * ([SurfaceState.apply]), so such a component keeps its reader, and a placement never compares
     * properties. A reader is released ([AgentCallValues.release]) when the placement leaves the
     * composition, renders a node that differs, or the pass that created the reader is discarded;
     * the bindings no other reader claims, the reader that replaces it included, are then given
     * back. [Invariant] The slot holds a released reader after the placement has left, and after
     * such a discarded pass until the placement's next pass; a binding claimed with it is not given
     * back before the surface is created again.
     */
    @Composable
    internal fun placedFor(node: ComponentNode): RenderScope {
        val placed =
            remember(this) {
                RenderScope(
                    state,
                    renderer,
                    resourceResolver,
                    pathPrefix,
                    index,
                    unknownComponent,
                    errorComponent,
                    budget,
                    missingComponent,
                    actionInterceptors,
                    loadingComponent,
                    ReaderSlot(),
                    leaving,
                    themeLayer,
                )
            }
        placed.readerSlot.reader = remember(state, node) { AgentCallReader(state.agentCallValues) }
        return placed
    }

    /**
     * Returns a copy of this scope whose actions pass [interceptor] first, before this scope's own.
     */
    internal fun withActionInterceptor(interceptor: ActionInterceptor): RenderScope =
        RenderScope(
            state,
            renderer,
            resourceResolver,
            pathPrefix,
            index,
            unknownComponent,
            errorComponent,
            budget,
            missingComponent,
            listOf(interceptor) + actionInterceptors,
            loadingComponent,
            readerSlot,
            leaving,
            themeLayer,
        )

    /**
     * This scope for a leaving subtree: reads resolve against the frozen data [root], writes and
     * actions are refused, and agent calls only read what is cached (RFC-0006 §6.5).
     *
     * [Invariant] A scope made from the result is leaving too. Built once per leaving entry and
     * kept, so [placedFor] keeps its scope across passes.
     */
    internal fun withLeaving(root: JsonElement): RenderScope =
        RenderScope(
            state,
            renderer,
            resourceResolver,
            pathPrefix,
            index,
            unknownComponent,
            errorComponent,
            budget,
            missingComponent,
            actionInterceptors,
            loadingComponent,
            readerSlot,
            LeavingFrame(root),
            themeLayer,
        )

    /**
     * Renders [content] with a scope whose `event` actions pass [interceptor] before any
     * interceptor installed further out and before the host's ([SurfaceHost.actionInterceptors]). A
     * container component wraps its children in it to handle their actions itself.
     *
     * [Invariant] [content] receives that scope, and it is [LocalRenderScope] inside [content];
     * children must be rendered through it (`it.RenderChild`, `it.RenderChildren`), not through the
     * outer scope. [Invariant] The scope is the same instance across recompositions while this
     * scope and [interceptor] are the same instances. [Anti-Pattern] Passing a new interceptor
     * instance on every recomposition (an unremembered lambda that captures changing state): each
     * pass makes a new scope, so template rows below are never skipped.
     */
    @Composable
    public fun WithActionInterceptor(
        interceptor: ActionInterceptor,
        content: @Composable (RenderScope) -> Unit,
    ) {
        val intercepted = remember(this, interceptor) { withActionInterceptor(interceptor) }
        androidx.compose.runtime.CompositionLocalProvider(LocalRenderScope provides intercepted) {
            content(intercepted)
        }
    }

    /**
     * Resolves an effective [ComponentNode] by applying the five-layer resolution order per
     * RFC-0002 §5.3.
     *
     * Layer 1 (catalog defaults) is handled by composable parameter defaults. Layer 2 (theme
     * component defaults) populates base properties and modifier ops. Layer 3 (active variant)
     * merges on top of defaults when selected by `node["variant"]` or
     * `defaults.properties["variant"]`. Layer 4 (interactive state layers) is evaluated in
     * [SDUI_STATE_PRECEDENCE] order across [activeStates]. Layer 5 (explicit node properties and
     * modifiers) overrides matching properties; the layers' modifier ops are ordered by the theme's
     * [ModifierOrder], the node's last by default.
     *
     * [Invariant] Idempotent: returns [node] immediately if it is already an
     * [EffectiveComponentNode] with matching [activeStates]. [Invariant] If [activeStates] is
     * omitted, defaults to [evaluateModelStates] derived from node properties prior to composition.
     * [Invariant] Modifier ops are ordered by the theme's `modifierOrder`; by default, in
     * resolution order: `defaults.modifier + variant.modifier + state.modifiers + node.modifier`.
     */
    public fun resolveEffectiveNode(
        node: ComponentNode,
        activeStates: Set<SduiState>? = null,
    ): ComponentNode {
        val baseNode = if (node is EffectiveComponentNode) node.rawNode else node
        val resolvedStates =
            activeStates
                ?: if (node is EffectiveComponentNode) node.activeStates
                else evaluateModelStates(baseNode)
        if (node is EffectiveComponentNode && node.activeStates == resolvedStates) return node

        val theme = this.theme
        val override = theme?.components?.get(baseNode.component)
        if (theme == null || override == null) {
            return if (resolvedStates.isEmpty()) baseNode
            else
                EffectiveComponentNode(
                    baseNode.id,
                    baseNode.component,
                    baseNode.props,
                    rawNode = baseNode,
                    activeStates = resolvedStates,
                )
        }

        // Layers 2 to 5: the segments are the one path S3's transitions share (#1188).
        val (segments, mergedProps, order) = themeLayers(baseNode, resolvedStates)
        val concatenatedModifiers = orderedChainOps(segments, order)

        // Layer 5: the node's own properties win over the theme's. They are layered, not copied
        // (#806).
        val modifier =
            if (concatenatedModifiers.isNotEmpty()) JsonArray(concatenatedModifiers) else null

        return EffectiveComponentNode(
            id = baseNode.id,
            component = baseNode.component,
            props = JsonObject(LayeredProps(baseNode.props, mergedProps, modifier)),
            rawNode = baseNode,
            activeStates = resolvedStates,
        )
    }

    /**
     * [resolveValue] for a DynamicBoolean property, read by
     * [ExpressionEvaluator.coerceDynamicBoolean]: null only for an unwritten property, so the
     * caller keeps its default; a written property that resolves to nothing reads false.
     */
    private fun resolveBooleanValue(element: JsonElement?): Boolean? = element?.let {
        ExpressionEvaluator.coerceDynamicBoolean(resolveValue(it))
    }

    /**
     * Checks whether [node] is in the enabled state by resolving its `enabled` property.
     *
     * [Invariant] Resolves dynamic data bindings via [resolveValue]. Defaults to true if
     * unspecified.
     */
    public fun isNodeEnabled(node: ComponentNode): Boolean {
        return resolveBooleanValue(node["enabled"]) ?: true
    }

    /**
     * Checks whether [node] is in the selected state by resolving its `selected` property.
     *
     * [Invariant] Resolves dynamic data bindings via [resolveValue]. Defaults to false if
     * unspecified.
     */
    public fun isNodeSelected(node: ComponentNode): Boolean {
        return resolveBooleanValue(node["selected"]) == true
    }

    /**
     * Checks whether [node] is in the checked state by resolving its `checked` or `value` property.
     *
     * [Invariant] Resolves dynamic data bindings via [resolveValue]. Defaults to false if
     * unspecified.
     */
    public fun isNodeChecked(node: ComponentNode): Boolean {
        val checked = resolveBooleanValue(node["checked"])
        if (checked != null) return checked
        val value = node["value"]?.let { resolveValue(it) }
        // A number is a Slider's or a TextField's value, never a checked state.
        if (
            value is JsonPrimitive &&
                !value.isString &&
                value.content != "true" &&
                value.content != "false"
        ) {
            return false
        }
        return ExpressionEvaluator.coerceDynamicBoolean(value)
    }

    /**
     * Checks whether [node] is in the expanded state by resolving its `expanded` property.
     *
     * [Invariant] Resolves dynamic data bindings via [resolveValue]. Defaults to false if
     * unspecified.
     */
    public fun isNodeExpanded(node: ComponentNode): Boolean {
        return resolveBooleanValue(node["expanded"]) == true
    }

    /**
     * Checks whether [node] is in the read-only state by resolving its `readOnly` property.
     *
     * [Invariant] Resolves dynamic data bindings via [resolveValue]. Defaults to false if
     * unspecified.
     */
    public fun isNodeReadOnly(node: ComponentNode): Boolean {
        return resolveBooleanValue(node["readOnly"]) == true
    }

    /**
     * Checks whether [node] is in the loading state by resolving its `loading` property.
     *
     * [Invariant] Resolves dynamic data bindings via [resolveValue]. Defaults to false if
     * unspecified.
     */
    public fun isNodeLoading(node: ComponentNode): Boolean {
        return resolveBooleanValue(node["loading"]) == true
    }

    /**
     * The failing results of [node]'s `checks`, in rule order and of every severity; empty when all
     * pass.
     *
     * [Invariant] A rule passes while a call routed to the agent that it evaluates waits for its
     * answer (RFC-0004 A.5), and fails once that call failed or was refused, and when a limit or an
     * error stops an expression it evaluates. [Invariant] Only [CheckSeverity.ERROR] results put
     * the node in the error state ([isNodeError], [evaluateChecks]); a WARNING or INFO result is
     * advisory. [Invariant] A `checks` array of more than 32 entries is not evaluated, since every
     * placement evaluates it on every pass: the result is one failing ERROR with the message
     * `Invalid value`, and one diagnostic. [Invariant] Costs at most 96 evaluations of an
     * expression: 32 rules, each with a value, a `min` and a `max`, and each evaluation has its own
     * 1,000 steps. A placement calls it more than once per pass
     * (docs/reference/protocol/messages.md, "The cost of one placement").
     */
    public fun checkResults(node: ComponentNode): List<CheckResult> {
        val checksArray = node["@checks"] as? JsonArray ?: return emptyList()
        if (checksArray.size > MAX_CHECKS) {
            SduiDiagnostics.reportOnce(
                "AnySDUI: surface '${echoedId(state.surfaceId)}': a component with more than $MAX_CHECKS checks is in " +
                    "error and none of them is evaluated"
            )
            return listOf(CheckResult(isValid = false, message = "Invalid value"))
        }
        return checksArray
            .map { ChecksEvaluator.evaluateRule(it, node, this) }
            .filter { !it.isValid }
    }

    /**
     * Evaluates all validation rules defined in [node]'s `checks` property.
     *
     * [Invariant] Returns the messages of the failing rules of severity [CheckSeverity.ERROR], in
     * arrival order. [Invariant] A rule passes while a call routed to the agent that it evaluates
     * waits for its answer, so a Button gated by it is enabled until the agent answers; it fails
     * once that call failed or was refused (RFC-0004 A.5), and when a limit or an error stops an
     * expression it evaluates. [Invariant] Evaluates dynamically against live [DataModel] via
     * [resolveValue].
     */
    public fun evaluateChecks(node: ComponentNode): List<String> {
        return checkResults(node)
            .filter { (it.severity ?: CheckSeverity.ERROR) == CheckSeverity.ERROR }
            .mapNotNull { it.message }
    }

    /**
     * Resolves the active user-facing error message for [node].
     *
     * [Invariant] Prioritizes the message of the first check rule failing with severity
     * [CheckSeverity.ERROR] (a WARNING or INFO failure is not an error message), falling back to
     * explicit string `errorMessage` or `error` properties, or "Invalid value" if in an error state
     * without a message.
     */
    public fun nodeErrorMessage(node: ComponentNode): String? {
        val checkErrors = evaluateChecks(node)
        if (checkErrors.isNotEmpty()) return checkErrors.first()
        val errorMsgProp =
            (resolveValue(node["errorMessage"]) as? JsonPrimitive)
                ?.takeIf { it.isString && it.content.isNotBlank() }
                ?.content
        if (errorMsgProp != null) return errorMsgProp
        val errorProp =
            (resolveValue(node["error"]) as? JsonPrimitive)
                ?.takeIf { it.isString && it.content.isNotBlank() }
                ?.content
        if (errorProp != null) return errorProp
        if (isNodeError(node)) return "Invalid value"
        return null
    }

    /**
     * Checks whether [node] is in the error state by resolving its `checks` that fail with severity
     * [CheckSeverity.ERROR], `isError`, or `error` properties. A WARNING or INFO failure does not
     * count.
     *
     * [Invariant] Resolves dynamic data bindings via [resolveValue]. Defaults to false if
     * unspecified.
     */
    public fun isNodeError(node: ComponentNode): Boolean {
        if (resolveBooleanValue(node["isError"]) == true) {
            return true
        }
        val errorVal = resolveValue(node["error"])
        if (errorVal is JsonPrimitive) {
            if (errorVal.booleanOrNull == true) return true
            if (errorVal.isString && errorVal.content.isNotBlank()) return true
        }
        return evaluateChecks(node).isNotEmpty()
    }

    /**
     * Evaluates all active model states for [node] based on resolved component properties.
     *
     * [Invariant] Evaluates states available prior to composition without transient input tracking.
     */
    public fun evaluateModelStates(node: ComponentNode): Set<SduiState> {
        val states = mutableSetOf<SduiState>()
        if (!isNodeEnabled(node)) states.add(SduiState.DISABLED)
        if (isNodeSelected(node)) states.add(SduiState.SELECTED)
        if (isNodeChecked(node)) states.add(SduiState.CHECKED)
        if (isNodeExpanded(node)) states.add(SduiState.EXPANDED)
        if (isNodeReadOnly(node)) states.add(SduiState.READ_ONLY)
        if (isNodeLoading(node)) states.add(SduiState.LOADING)
        if (isNodeError(node)) states.add(SduiState.ERROR)
        return states
    }

    /**
     * Conditionally allocates or retrieves the [MutableInteractionSource] for [node] if the active
     * theme declares interactive state styling for this component type or if the component is
     * interactive.
     *
     * [Invariant] Returns null if no state styling is declared and component has no click actions,
     * incurring zero overhead. [Invariant] Scoped to [SurfaceState], preserving instance
     * memoization across derived [RenderScope] instances. [Invariant] In a leaving scope it returns
     * the copy's own source, never the shared one.
     */
    public fun interactionSource(node: ComponentNode): MutableInteractionSource? {
        val baseNode = if (node is EffectiveComponentNode) node.rawNode else node
        val hasStateStyles = theme?.hasStateOverrides(baseNode.component) == true
        val isInteractive =
            baseNode["onClick"] != null ||
                baseNode["action"] != null ||
                baseNode["clickable"] != null
        if (!hasStateStyles && !isInteractive) return null
        // A leaving copy never shares a source with a live placement of the same id.
        return leaving?.sourceFor(baseNode.id) ?: state.interactionSourceFor(baseNode.id)
    }

    /**
     * Resolves a property value dynamically: a literal is returned as-is, a `{"@path"}` binding is
     * read from the data model relative to this scope, and a `{"@call", "args"}` function call is
     * evaluated synchronously by [ExpressionEvaluator] (nested calls, `formatString` templates,
     * `and`/`or`/`not`, `@index` with `offset`, and the formatting functions).
     *
     * [Invariant] A function the renderer does not implement, and no catalog declares `agentOnly`
     * or requires a user activation for, is sent to the agent as `callAgentFunction`, declared or
     * not (RFC-0004 A.5; a host that validates has refused an undeclared name already): the call
     * resolves to `null` until the agent answers and after a failure, keeps the previous answer
     * while a call with changed arguments is pending, and calls again only when its evaluated
     * arguments change, or after a failure for a binding that reads it anew. An argument with no
     * value yet (pending, failed or refused) keeps the call from being sent, and the enclosing
     * function from running. A settled answer is kept on the surface and read by a later binding of
     * the same call. A function in a template part, and a `@` name, is never sent. A scope whose
     * surface has no host routes nothing. [Invariant] A string of more than 64,000 characters is no
     * value (`null`), whether it is a literal, read from the data model or the result of a call,
     * and so is a `{"@path"}` of more than 1,024 characters or more than 50 `/`, counted on the
     * path as written and as resolved in this scope. Each reports one diagnostic per surface, with
     * the limit and without the content. A list or an object is returned whole. [Invariant] Never
     * suspends or throws; a call that cannot be evaluated resolves to `null`. Bound, parse,
     * unknown-function and `@index`-scope failures also report one diagnostic. The legacy
     * `{"@path": "@index"}` still resolves to the loop index, and an empty path in a template item
     * is the item. [Invariant] On a surface with a host a call that resolves to no catalog (it
     * names one the host does not hold, or names none and the surface has no default), that a
     * function refuses (see [ExpressionFunctions]) or that the catalog declares `agentOnly` (see
     * [rendererCallRefusal]), stops the whole evaluation with no value and is sent once as a
     * `CATALOG_NOT_FOUND` or `EXPRESSION_ERROR` error on the wire. Each call resolves its catalog
     * on its own: a nested call does not inherit its parent's.
     */
    override fun resolveValue(element: JsonElement?): JsonElement? {
        if (element == null) return null
        if (element is JsonObject) {
            // An object that breaks the reserved-key grammar is a literal (#1205 L4).
            if (reservedKeyFault(element) != null) {
                return state.boundedString(unescapeReservedKeys(element))
            }
            val pathVal = element[A2uiMessageSerializer.KEY_BINDING_PATH]
            if (pathVal is JsonPrimitive && pathVal.isString) return resolvePath(pathVal.content)
            val callVal = element[A2uiMessageSerializer.KEY_CALL]
            if (callVal is JsonPrimitive && callVal.isString) {
                val host = state.host
                val ctx =
                    EvalContext(
                        resolvePath = ::resolvePath,
                        index = index,
                        agentCall = agentCall(),
                        catalogFailure = host?.let { { id -> it.catalogFailure(state, id) } },
                        regexBudget = regexBudget,
                        functions =
                            host?.let { it.pureCalls.wrap(it.expressionFunctions) }
                                ?: ExpressionFunctions.DEFAULT,
                        callerRefusal =
                            host?.let {
                                { name, id -> it.rendererCallRefusal(name, id ?: state.catalogId) }
                            },
                        onFailure =
                            host?.let {
                                { failure ->
                                    it.reportEvaluationFailure(
                                        state.surfaceId,
                                        failure,
                                        readerSlot.reader?.id ?: 0,
                                    )
                                }
                            },
                    )
                val result = ExpressionEvaluator.evaluate(element, ctx)
                // An evaluation that a limit or an error stopped has no value. In a check that must
                // not read as "no constraint", whether or not an agent call was reached before it.
                if (ctx.stopped && unanswered != null) unanswered = true
                // A failed evaluation is "no value" (Kotlin null), so callers' `?: fallback`
                // applies instead of "null" text.
                return if (result == JsonNull) null else state.boundedString(result)
            }
            return state.boundedString(unescapeReservedKeys(element))
        }
        return state.boundedString(element)
    }

    /**
     * Non-null while a check is evaluated; true once an agent call it read failed or was refused,
     * or an evaluation it made was stopped by a limit or an error.
     */
    private var unanswered: Boolean? = null

    /** True once an agent call the running check read is still waiting for its answer. */
    private var waiting = false

    /**
     * Runs the check [block]. It fails when an agent call it read, at any depth, failed or was
     * refused, or when an expression it evaluated was stopped by a limit or an error, which leaves
     * no value whether or not an agent call was reached. It passes while an agent call it read is
     * still pending (blueprint "Checks": a rule that waits does not fail), unless one of those
     * failures also happened. While it runs, a call resolves to no value and not to its previous
     * answer, so a check never passes on the answer to other arguments.
     */
    override fun requiringAgentAnswers(block: () -> Boolean): Boolean {
        val outerFailed = unanswered
        val outerWaiting = waiting
        unanswered = false
        waiting = false
        try {
            val passed = block()
            return when {
                unanswered == true -> false
                waiting -> true
                else -> passed
            }
        } finally {
            unanswered = if (outerFailed == null) null else outerFailed || unanswered == true
            waiting = outerWaiting || waiting
        }
    }

    /**
     * Whether [text] is over the 64,000 characters a surface shows; reports one diagnostic per
     * surface when it is.
     */
    override fun refusesText(text: String): Boolean = state.refusesText(text)

    /** The surface's shared step budget for evaluating regular expressions. */
    override val regexBudget: RegexStepBudget
        get() = state.regexBudget

    /**
     * The evaluator's hook for a function the renderer does not implement; null without a host, so
     * nothing routes.
     *
     * [Invariant] [Routing] decides each call: a refused one stops the evaluation with an
     * `EXPRESSION` failure, a local one is not routed. A routed call evaluates its arguments first;
     * when one of them has no value the call is not sent and has none itself. Its arguments are
     * then parsed with [parseDeclaredArgs] (the declaration's schema, or none for an undeclared
     * name), a refusal stopping the evaluation, and the call is read under the placement's reader.
     * A call without a value raises [EvalContext.unsettled]; in a check a failed one also fails the
     * check and a pending one lets it pass.
     */
    private fun agentCall():
        ((Any, String, String?, EvalContext, () -> Map<String, JsonElement>) -> JsonElement?)? {
        val host = state.host ?: return null
        return { site, name, callCatalogId, ctx, args ->
            val catalogId = callCatalogId ?: state.catalogId
            when (val routing = host.routingOf(name, catalogId, userActivated = false)) {
                Routing.Local -> null
                is Routing.Refused ->
                    throw EvaluationFailure(EvaluationFailureKind.EXPRESSION, routing.message)
                is Routing.Agent -> {
                    val inCheck = unanswered != null
                    val before = ctx.unsettled
                    val evaluated = args()
                    if (ctx.unsettled > before) {
                        // An argument has no value yet: this call is not made, and has none.
                        JsonNull
                    } else {
                        val parsed =
                            when (
                                val one =
                                    parseDeclaredArgs(
                                        routing.definition?.argsSchema ?: JsonObject(emptyMap()),
                                        JsonObject(evaluated),
                                        name,
                                    )
                            ) {
                                is ParsedArgs.Invalid ->
                                    throw EvaluationFailure(
                                        EvaluationFailureKind.EXPRESSION,
                                        one.message,
                                    )
                                is ParsedArgs.Valid -> one.args
                            }
                        read(host, site, FunctionInvocation(name, catalogId, parsed), inCheck, ctx)
                    }
                }
            }
        }
    }

    /** Reads the answer of [invocation] at [site] for the running evaluation [ctx]. */
    private fun read(
        host: SurfaceHost,
        site: Any,
        invocation: FunctionInvocation,
        inCheck: Boolean,
        ctx: EvalContext,
    ): JsonElement {
        // A check has a site of its own: it reads a nested call differently from a property (no
        // previous answer), so on a shared site the two would keep replacing each other's
        // invocation and call in a loop. Each placement's reader has sites of its own, so a new
        // binding after a failure calls again and the same binding does not (#1582, L5).
        val key = listOf(site, pathPrefix, index, inCheck, readerSlot.reader?.id ?: 0)
        val answer =
            if (leavingData != null) {
                // A leaving child shows the last answer and never calls (RFC-0006 §6.5).
                state.agentCallValues.peek(key)
            } else {
                state.agentCallValues.read(
                    key,
                    invocation,
                    readerSlot.reader,
                    keepPrevious = !inCheck,
                ) {
                    // A transport may read the data model while sending; that must not subscribe
                    // this composition to it.
                    Snapshot.withoutReadObservation {
                        host.startAgentCall(
                            state.surfaceId,
                            it.call,
                            it.args,
                            it.catalogId,
                            SurfaceHost.DEFAULT_AGENT_CALL_TIMEOUT_MS,
                            null,
                            true,
                        ) { id, result ->
                            (result as? FunctionResult.Failure)?.let { failure ->
                                host.reportRoutedFailure(state.surfaceId, it.call, id, failure)
                            }
                        }
                    }
                }
            }
        if (answer == null) {
            ctx.unsettled++
            val failed =
                leavingData == null &&
                    state.agentCallValues.statusOf(key) == AgentCallValues.Status.FAILED
            if (inCheck) {
                if (failed) unanswered = true else waiting = true
            }
        }
        return answer ?: JsonNull
    }

    private fun resolvePath(path: String): JsonElement? {
        if (path == "@index" || path == "/@index") return index?.let { JsonPrimitive(it) }
        return observe(readPath(path) ?: return null)
    }

    /**
     * The render-path read of the resolved data path [path]: [SurfaceState.observePointer] on the
     * live model, and in a leaving scope the same bounds over the frozen root (RFC-0006 §6.5), so
     * nothing a leaving child reads subscribes it to the live model.
     */
    internal fun observe(path: String): JsonElement? {
        val frozen = leavingData ?: return state.observePointer(path)
        if (state.refusesReadPath(path)) return null
        return state.boundedString(DataModel.readFrozen(frozen, path))
    }

    /**
     * [resolveValue] for an imperative run, which may resume on any thread: a `{"@path"}` reads the
     * published tree ([SurfaceState.resolvePointer], or the frozen root of a leaving scope) and
     * subscribes nothing, and any other value is a literal. [Invariant] Touches no composition-only
     * state: no tracked path, no agent call value, no check state. The run evaluates calls itself;
     * a call object reaching here is a literal.
     */
    internal fun resolvePublished(element: JsonElement): JsonElement? {
        if (element is JsonObject && reservedKeyFault(element) == null) {
            val pathVal = element[A2uiMessageSerializer.KEY_BINDING_PATH]
            if (pathVal is JsonPrimitive && pathVal.isString) return readPublished(pathVal.content)
        }
        return state.boundedString(
            if (element is JsonObject) unescapeReservedKeys(element) else element
        )
    }

    /** The value at [path] as [resolvePublished] reads it; `@index` is the loop index. */
    internal fun readPublished(path: String): JsonElement? {
        if (path == "@index" || path == "/@index") return index?.let { JsonPrimitive(it) }
        val resolved = readPath(path) ?: return null
        val frozen = leavingData
        return state.boundedString(
            if (frozen != null) DataModel.readFrozen(frozen, resolved)
            else state.resolvePointer(resolved)
        )
    }

    /**
     * [resolveScopedPath] for a read; null for a path the read refuses, as written (it is then not
     * copied under the prefix) or as resolved.
     */
    internal fun readPath(path: String): String? =
        if (state.refusesReadPath(path)) null
        else resolveScopedPath(path).takeUnless(state::refusesReadPath)

    /**
     * Whether the property [prop] of [node] has a value now: the test a readiness gate asks of a
     * required property ([CatalogRenderer.isReady], `@SduiReadyWhenResolved`).
     *
     * [Invariant] True when the effective node has no such property, and when the property resolves
     * ([resolveValue]) to anything but no value or JSON `null`. So a literal is resolved, and a
     * path with no value, a stored or literal JSON `null`, and a first agent call not yet answered
     * are not. [Invariant] Cannot tell "not yet" from "never": a failed or limited call, `@index`
     * outside a row and an agent call on a surface with no host stay unresolved. A call whose
     * arguments changed keeps its previous answer while the new one is pending, and reads as
     * resolved with it.
     */
    public fun isResolved(node: ComponentNode, prop: String): Boolean {
        val element = resolveEffectiveNode(node)[prop] ?: return true
        val value = resolveValue(element)
        return value != null && value != JsonNull
    }

    /**
     * Resolves a string value dynamically (literals, path pointers, function calls).
     *
     * [Invariant] Null for a string of more than 64,000 characters, as [resolveValue] is: the bound
     * on each text a placement asks the UI to lay out. A component that reads several strings is
     * bound on each, not on their sum. [Invariant] Sees model states only and never animates: a
     * theme's transient-state `properties` do not reach it (RFC-0006 MD-4).
     */
    public fun string(node: ComponentNode, prop: String): String? {
        val effectiveNode = resolveEffectiveNode(node)
        val element = resolveValue(effectiveNode[prop]) ?: return null
        return (element as? JsonPrimitive)?.content
    }

    /**
     * Resolves a theme-resource token from a `ColorRef`, `TypographyRef` or `IconRef` property.
     *
     * [Invariant] Accepts both wire shapes: the catalog-declared object `{"type": "color", "value":
     * "primary"}` and a bare token string `"primary"`. Only the reference's `value` is returned;
     * the caller resolves it against the catalog's theme tokens, or parses it as a hex colour.
     * [Invariant] Sees model states only and never animates: a theme's transient-state `properties`
     * reach colour, dp and listed float parameters through [animatedColor], [animatedDp],
     * [animatedFloat] and the `resolved*` accessors, not through this (RFC-0006 MD-4). [Recipe]
     * Decoding a colour property
     *
     * ```kotlin
     * val token = scope.resourceToken(node, "containerColor")
     * val color = token?.let { resolveDsColor(it) } ?: DsTheme.colors.surface
     * ```
     */
    public fun resourceToken(node: ComponentNode, prop: String): String? {
        val effectiveNode = resolveEffectiveNode(node)
        return when (val element = resolveValue(effectiveNode[prop])) {
            null -> null
            is JsonPrimitive -> element.content
            is JsonObject -> (element["value"] as? JsonPrimitive)?.content
            else -> null
        }
    }

    /**
     * Resolves a boolean value dynamically (literals, path pointers, function calls).
     *
     * [Invariant] Null only when [prop] is not written; a written value is read by
     * [ExpressionEvaluator.coerceDynamicBoolean], so one that resolves to nothing is false.
     *
     * [Invariant] Sees model states only and never animates, so a theme cannot change what a
     * boolean does on hover or press (RFC-0006 MD-4).
     */
    public fun boolean(node: ComponentNode, prop: String): Boolean? {
        val effectiveNode = resolveEffectiveNode(node)
        return resolveBooleanValue(effectiveNode[prop])
    }

    /**
     * Resolves a numeric value dynamically (literals, path pointers, function calls).
     *
     * [Invariant] The value is a number when it is a JSON number or a string written as one
     * (`"8"`); any other text (`"8f"`, `"0x10"`, `" 8"`, `"+8"`, `".5"`, `"NaN"`) is null on every
     * target. [Invariant] Never an infinity or NaN: a number that is out of a Double's range
     * (`1e999`) is null, as a value that is no number is, so the property takes its default.
     * [Invariant] Sees model states only and never animates: a theme's transient-state `properties`
     * do not reach it, and a `Float` style parameter reads [animatedFloat] instead (RFC-0006 MD-4).
     */
    public fun number(node: ComponentNode, prop: String): Double? {
        val effectiveNode = resolveEffectiveNode(node)
        val element = resolveValue(effectiveNode[prop]) ?: return null
        return (element as? JsonPrimitive)?.decimalOrNull()?.takeIf { it.isFinite() }
    }

    /**
     * Renders child nodes assigned to the specified property slot (e.g. "children", "content",
     * "child"). Supports single child IDs, static child ID arrays, and dynamic template objects
     * `{"componentId": "...", "path": "..."}`.
     *
     * [Invariant] Template form observes the row keys, not the size; rows are keyed by item `id`,
     * else by index (motion rows by index), so a row inserted at 0 leaves the other rows' state in
     * place and an item write recomposes only its readers. Deleting an element recomposes every row
     * that reads the array's elements (the whole array is invalidated). A target that is not an
     * array renders nothing; a missing template component draws the surface's loading slot when it
     * has one, else the error component. [Invariant] A child or row whose renderer reports it not
     * ready ([CatalogRenderer.isReady]) draws the loading slot in its place, or nothing without
     * one, and is not rendered in that pass. [Invariant] Never recurses on a reference cycle: a
     * child or template id already on the render path from the root reports the cycle through
     * [SduiDiagnostics] and draws [RenderErrorComponent] for that node instead, whatever the
     * template's data. The cycle and the depth report below are each made once per composition
     * applied, for the first offending placement; every offending placement draws its error
     * component. [Invariant] Never renders deeper than [SurfaceHost.MAX_NESTING_DEPTH] levels below
     * the root (a chain of one more component): the next child or template is reported and drawn as
     * [RenderErrorComponent] instead, whatever the template's data (an empty list at the limit
     * draws it too). This bound holds whatever reached the surface, for every child rendered
     * through this function or [RenderChild]; the ingress chain check in [SurfaceHost.apply] only
     * rejects early what it can see. [Invariant] Counts against the surface's render budget
     * ([SurfaceHost.MAX_RENDERED_COMPONENTS]): the entry past it is drawn as [RenderErrorComponent]
     * and the rest of that id array or template list is not composed. [Invariant] Reads at most the
     * first [SurfaceHost.MAX_RENDERED_COMPONENTS] + 1 entries of an id array, in place: an entry
     * that is not an id takes no placement, so the count of entries is the bound. An id after that
     * many entries is not placed. [Invariant] A template whose path is over the read bound
     * ([resolveValue]) renders no row, with one diagnostic. [Invariant] On the scope [WithTheme]
     * hands to its content, [node]'s own [prop] is read under the theme [node] was placed under,
     * not the wrapper's; the children rendered get the wrapper. [Invariant] Under a theme whose
     * `motion` declares an `enter` or `exit` for any component, the children of a list that is its
     * own Column or Row (its container provided [LocalColumnScope] or [LocalRowScope] to its
     * children) enter and exit (RFC-0006 MD-5): an id that joins the list, or a template row that
     * is added, plays the `enter` of its component; one that leaves plays its `exit` as an inert
     * copy of what it last showed, reading the data as of the last applied frame, with no pointer
     * input, focus, semantics, writes, actions or agent calls, and the copy is dropped at once when
     * the id is placed again anywhere on the surface. At most [MAX_CHILD_MOTIONS] children of a
     * surface enter or leave at once and a child that has no slot snaps or vanishes. Nothing enters
     * on the first composition of a list or after `createSurface`. A single-id slot, a list whose
     * container provided no scope of its own (a card- or box-like parent), a list inside a leaving
     * copy and a theme without such a declaration render and remove children at once.
     */
    @Composable
    public fun RenderChildren(node: ComponentNode, prop: String) {
        val effectiveNode = (callerScope ?: this).resolveEffectiveNode(node)
        val propElement = effectiveNode[prop] ?: return
        val ancestors = LocalRenderAncestors.current
        when (propElement) {
            is JsonPrimitive -> RenderChild(propElement.content)
            is JsonArray -> {
                val axis = childMotionAxis()
                if (axis != null) {
                    RenderMotionChildren(node.id, propElement, axis)
                } else {
                    // No copy of the array, and no entry past the budget is read: an entry that is
                    // no id takes no unit.
                    for (i in 0 until minOf(propElement.size, budget.limit + 1)) {
                        val childId = (propElement[i] as? JsonPrimitive)?.content
                        if (childId == null) {
                            // not an id
                        } else if (!budget.placementGranted()) {
                            RenderBudgetError(childId)
                            break
                        } else {
                            RenderGrantedChild(childId)
                        }
                    }
                }
            }
            is JsonObject -> {
                // Dynamic list template form: {"componentId": "tpl", "path": "/items"}
                val templateComponentId = (propElement["componentId"] as? JsonPrimitive)?.content
                val scopedPath = (propElement["path"] as? JsonPrimitive)?.content?.let(::readPath)
                if (templateComponentId != null && scopedPath != null) {
                    val childNode = observeComponent(state, templateComponentId)
                    val keys = rememberTemplateKeys(scopedPath)
                    val itemCount = keys?.size
                    if (childNode != null && templateComponentId in ancestors) {
                        RenderCycleError(childNode, ancestors)
                    } else if (
                        childNode != null && ancestors.size > SurfaceHost.MAX_NESTING_DEPTH
                    ) {
                        RenderDepthError(childNode)
                    } else if (childNode != null && itemCount != null) {
                        androidx.compose.runtime.CompositionLocalProvider(
                            LocalRenderAncestors provides ancestors + templateComponentId
                        ) {
                            val axis = childMotionAxis()
                            if (axis != null) {
                                RenderMotionRows(
                                    node.id,
                                    templateComponentId,
                                    childNode,
                                    scopedPath,
                                    itemCount,
                                    axis,
                                )
                            } else {
                                for (idx in 0 until itemCount) {
                                    // The unit is taken here, outside the row, so `TemplateRow`
                                    // stays skippable.
                                    val granted =
                                        key(keys[idx]) {
                                            budget.placementGranted().also {
                                                if (it) {
                                                    // `scopedPath` is already resolved in this
                                                    // scope; the row must not nest it again.
                                                    // The node as stored: each row resolves it in
                                                    // its own item scope (#525).
                                                    TemplateRow(
                                                        this,
                                                        childNode,
                                                        idx,
                                                        "$scopedPath/$idx",
                                                    )
                                                } else {
                                                    RenderBudgetError(templateComponentId)
                                                }
                                            }
                                        }
                                    if (!granted) break
                                }
                            }
                        }
                    } else if (childNode == null) {
                        if (loadingComponent != null && state.host?.missingChildrenFailed != true) {
                            RenderLoadingComponent(templateComponentId)
                        } else {
                            RenderErrorComponent(
                                templateComponentId,
                                "Missing template component reference: ${echoedId(templateComponentId)}",
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * Renders the children [prop] of [node] names through the scope a wrapper ([WithTheme],
     * [WithActionInterceptor]) provides around this slot, else through this scope: what a
     * KSP-generated slot lambda calls.
     *
     * [Invariant] [LocalRenderScope] is read in composition at the slot, so a generated container
     * that wraps its slot hands the wrapper to every child and template row. [Invariant] Not
     * inline, so emitted code compiles without inlining a composable getter.
     */
    @Composable
    public fun RenderSlot(node: ComponentNode, prop: String) {
        (LocalRenderScope.current ?: this).RenderChildren(node, prop)
    }

    /**
     * Renders the component [childId] as a child of the node being rendered, with the same cycle
     * guard and depth limit as [RenderChildren].
     *
     * [Invariant] A missing id draws the surface's loading slot when it has one (the child may
     * arrive in a later `updateComponents`), else the "Missing component reference" placeholder.
     * After a signalled turn ended on a STRICT validating host ([SurfaceHost.endTurn]) a missing id
     * draws the placeholder even with a loading slot, until the next [SurfaceHost.beginTurn].
     * [Invariant] A child whose renderer reports it not ready ([CatalogRenderer.isReady]) draws the
     * loading slot, or nothing without one, and is not rendered in that pass. [Invariant] Takes one
     * placement of the surface's render budget ([SurfaceHost.MAX_RENDERED_COMPONENTS]), also for a
     * missing, cycle or depth placeholder; past the budget it draws [RenderErrorComponent] instead.
     * [Anti-Pattern] Rendering a child id held outside a slot [RenderChildren] reads (e.g. inside
     * an array of objects) with `renderer.Render` bypasses the cycle guard, the depth limit, the
     * render budget and the readiness gate (the child is rendered with its missing value), and
     * recurses on a cycle; call this instead. [Anti-Pattern] A loop over this function does not
     * stop at the budget and is not told of a refusal: each refused call draws its own placeholder.
     * Bound the loop, or keep the ids in a slot [RenderChildren] reads.
     */
    @Composable
    public fun RenderChild(childId: String) {
        if (budget.placementGranted()) RenderGrantedChild(childId) else RenderBudgetError(childId)
    }

    /**
     * Renders [childId] for a placement that already holds its budget unit; a restart scope of its
     * own.
     *
     * [Invariant] With [snapshot] (and a leaving scope) it renders that node, not the live one: the
     * inert copy of a child that left its list (RFC-0006 §6.5). [Invariant] [enter] is the enter
     * the placement plays and [entry] records the node it last rendered; both are only for a live
     * placement in a child list that plays enter and exit. [Invariant] Under a theme that declares
     * an enter or exit a live placement counts itself in [SurfaceState.liveRefs] while it is
     * composed, and drops the leaving copies of its id when it appears.
     */
    @Composable
    internal fun RenderGrantedChild(
        childId: String,
        snapshot: ComponentNode? = null,
        enter: EnterMotion? = null,
        entry: ChildEntry? = null,
    ) {
        val ancestors = LocalRenderAncestors.current
        val live = snapshot == null && leavingData == null
        if (live) {
            val motion = state.theme?.motion
            if (remember(motion) { motion.declaresChildMotion() }) {
                remember(state, childId) { LiveRef(state, childId) }
            }
        }
        if (leaving != null && snapshot == null) {
            // A descendant of a leaving child: a live placement of its id that appears elsewhere
            // drops the copy that shows it.
            val copy = LocalLeavingCopy.current
            if (copy != null) remember(state, childId, copy) { DescendantRef(state, childId, copy) }
        }
        val childNode = snapshot ?: observeComponent(state, childId)
        if (entry != null) SideEffect { entry.node = childNode }
        when {
            childNode == null ->
                if (loadingComponent != null && state.host?.missingChildrenFailed != true)
                    RenderLoadingComponent(childId)
                else RenderErrorComponent(childId, "Missing component reference")
            childId in ancestors -> RenderCycleError(childNode, ancestors)
            ancestors.size > SurfaceHost.MAX_NESTING_DEPTH -> RenderDepthError(childNode)
            else -> {
                val placed = placedFor(childNode)
                val effectiveChild = placed.resolveEffectiveNode(childNode)
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalComponentId provides effectiveChild.id,
                    LocalRenderAncestors provides ancestors + childId,
                    LocalRenderScope provides placed,
                    LocalEnterMotion provides enter,
                ) {
                    placed.RenderWhenReady(effectiveChild)
                }
            }
        }
    }

    /**
     * Renders [node] when its renderer reports it ready, else the loading slot; `Render` is not
     * called then.
     */
    @Composable
    internal fun RenderWhenReady(node: ComponentNode) {
        // Every placement comes through here (root, child, template row), so this is where the path
        // grows (#1075).
        val above = LocalPathModifierOps.current?.let { it.above + it.own } ?: 0
        val path = remember(above) { PathModifierOps(above) }
        // The scope this placement inherits, wrapped, so a child list can tell a container that
        // provides its own scope from one that passes its parent's through (RFC-0006 §6.5).
        val column = LocalColumnScope.current
        val row = LocalRowScope.current
        val placedColumn =
            if (column == null || column is PlacementColumnScope) column
            else remember(column) { PlacementColumnScope(column) }
        val placedRow =
            if (row == null || row is PlacementRowScope) row
            else remember(row) { PlacementRowScope(row) }
        androidx.compose.runtime.CompositionLocalProvider(
            LocalPathModifierOps provides path,
            LocalColumnScope provides placedColumn,
            LocalRowScope provides placedRow,
        ) {
            if (renderer.isReady(node, this)) renderer.Render(node, this)
            else RenderLoadingComponent(node.id)
        }
    }

    /** Draws the surface's loading slot for [componentId]; nothing when the surface has none. */
    @Composable
    internal fun RenderLoadingComponent(componentId: String) {
        loadingComponent?.invoke(componentId)
    }

    /**
     * What a parent can know of the child [childId] without composing it.
     *
     * [Invariant] [ChildRenderState.LOADING] when the id is not on the surface (but
     * [ChildRenderState.FAILED] after a signalled turn ended, see [SurfaceHost.endTurn]) or the
     * child's renderer reports it not ready; [ChildRenderState.FAILED] when no renderer draws its
     * component (under several catalogs: the catalog the child resolves to lacks it, whatever the
     * others hold); else [ChildRenderState.READY]. [Invariant] Reads snapshot state, so a
     * composable that calls it recomposes when the answer may change. [Invariant] The child's
     * [CatalogRenderer.isReady] is asked in this scope: for a template component with item-relative
     * bindings the answer is not per row, and a binding routed to the agent can send its call for a
     * child the caller never draws. [Anti-Pattern] Reading READY as "will draw without an error": a
     * decode failure (a required property with no value), a reference cycle, the depth limit and
     * the render budget show only when the child composes.
     */
    public fun childState(childId: String): ChildRenderState {
        val node =
            resolveEffectiveNode(
                state.components[childId]
                    ?: return if (state.host?.missingChildrenFailed == true) ChildRenderState.FAILED
                    else ChildRenderState.LOADING
            )
        val drawing =
            if (renderer is CompositeCatalogRenderer) renderer.rendererFor(node, this) else renderer
        return when {
            drawing == null || !drawing.canRender(node.component) -> ChildRenderState.FAILED
            renderer.isReady(node, this) -> ChildRenderState.READY
            else -> ChildRenderState.LOADING
        }
    }

    /**
     * Reports the cycle that re-enters [node] below [ancestors], to the log and to the agent as
     * `CYCLIC_REFERENCE`, and draws the node error component for it, or a zero-size node with no
     * hook.
     *
     * [Invariant] Agent-supplied ids are bounded in the message: each is cut by `echoedId` and at
     * most [MAX_ECHOED_CYCLE_IDS] path ids are listed; the log line runs once per composition
     * applied, naming the first offending placement. The agent's report is sent once per surface
     * and cycle text, hook or not (see [SurfaceHost.reportOnce] for the bound).
     */
    @Composable
    private fun RenderCycleError(node: ComponentNode, ancestors: Set<String>) {
        val path = ancestors.dropWhile { it != node.id } + node.id
        val shown = path.take(MAX_ECHOED_CYCLE_IDS).joinToString(" → ") { echoedId(it).orEmpty() }
        val cycle =
            if (path.size > MAX_ECHOED_CYCLE_IDS)
                "$shown → … (+${path.size - MAX_ECHOED_CYCLE_IDS})"
            else shown
        val message = "Reference cycle in surface '${echoedId(state.surfaceId)}': $cycle"
        ReportOncePerPass(budget.cycleReport, "[${A2uiError.CYCLIC_REFERENCE}] $message")
        SideEffect { state.host?.reportOnce(state.surfaceId, A2uiError.CYCLIC_REFERENCE, message) }
        if (errorComponent != null) errorComponent.invoke(node, IllegalStateException(message))
        else RenderFallbackNode(node.id, "cyclic")
    }

    /**
     * Reports that [node] would render deeper than [SurfaceHost.MAX_NESTING_DEPTH] levels below the
     * root and draws the node error component for it; the report runs once per composition applied,
     * naming the first offending placement, with bounded ids.
     */
    @Composable
    private fun RenderDepthError(node: ComponentNode) {
        val message =
            "Nesting limit in surface '${echoedId(state.surfaceId)}': component '${echoedId(node.id)}' is " +
                "more than ${SurfaceHost.MAX_NESTING_DEPTH} levels below the root"
        ReportOncePerPass(budget.depthReport, message)
        RenderErrorComponent(node, IllegalStateException(message))
    }

    /**
     * Notes [message] on [report] when the pass in which this placement first composes with it is
     * applied, and reports whatever is pending right after. The note is a `DisposableEffect`
     * because of when it runs, not for its key: a composition that is applied runs the
     * `DisposableEffect` of every placement, in placement order, before its first `SideEffect`, so
     * the first side effect reports the first message and the rest find nothing. A keyed
     * `SideEffect` would note and take per placement. A pass that is never applied notes nothing.
     * [Invariant] The bound is one report per composition applied: a part of the surface drawn in a
     * composition of its own (a dialog's content) reports for itself.
     */
    @Composable
    private fun ReportOncePerPass(report: PassReport, message: String) {
        DisposableEffect(message) {
            report.note(message)
            onDispose {}
        }
        SideEffect { report.take()?.let { SduiDiagnostics.report("AnySDUI: $it") } }
    }

    /**
     * Reports that the placement of [childId] is past the surface's render budget and draws the
     * error component for it; the first refusal since the last release reports, so at most one
     * report per pass, with bounded ids.
     */
    @Composable
    internal fun RenderBudgetError(childId: String) {
        val message =
            "Render budget in surface '${echoedId(state.surfaceId)}': component '${echoedId(childId)}' is " +
                "not rendered, the surface already places ${budget.limit} components"
        if (budget.firstRefusal()) SduiDiagnostics.report("AnySDUI: $message")
        val node = state.components[childId]
        if (node != null) {
            RenderErrorComponent(node, IllegalStateException(message))
        } else {
            RenderErrorComponent(echoedId(childId).orEmpty(), message)
        }
    }

    /**
     * Draws the placeholder for a component whose type no renderer draws, and reports it to the
     * agent as `UNKNOWN_COMPONENT_TYPE`.
     *
     * [Invariant] The report is sent whether or not a host hook draws the node, once per surface
     * and component (see [SurfaceHost.reportOnce] for the bound); it is the same text as the
     * diagnostic line. With no hook the node is zero-size and invisible, and carries no
     * accessibility meaning.
     */
    @Composable
    public fun UnknownComponent(node: ComponentNode) {
        val message = remember(node.id, node.component) { unknownComponentText(node) }
        SideEffect {
            val host = state.host
            // With a host the line is logged only when the ledger admits the send, so it has the
            // same bound; without one it falls back to the process-wide once-only log.
            if (
                host == null ||
                    host.reportOnce(state.surfaceId, A2uiError.UNKNOWN_COMPONENT_TYPE, message)
            )
                SduiDiagnostics.reportOnce(
                    "AnySDUI: [${A2uiError.UNKNOWN_COMPONENT_TYPE}] $message"
                )
        }
        if (unknownComponent != null) {
            unknownComponent.invoke(node)
            return
        }
        RenderFallbackNode(node.id, "unknown-type")
    }

    /** A zero-size node that carries the [RenderFallback] of the component [componentId]. */
    @Composable
    private fun RenderFallbackNode(componentId: String, fallbackState: String) {
        Box(
            Modifier.size(0.dp).semantics {
                this[A2uiRenderFallback] = RenderFallback(componentId, fallbackState)
            }
        )
    }

    /** Draws and reports an unrecognized component type as [UnknownComponent] does. */
    @Composable
    internal fun RenderUnknownComponent(node: ComponentNode) {
        UnknownComponent(node)
    }

    /**
     * Renders fallback error UI when a component node fails decoding or rendering.
     *
     * [Invariant] Never throws; degrades gracefully to an in-place red indicator box.
     */
    @Composable
    public fun RenderErrorComponent(node: ComponentNode, exception: Throwable) {
        if (errorComponent != null) {
            errorComponent.invoke(node, exception)
            return
        }
        Box(
            modifier = Modifier.background(Color(0xFFFCE8E6)).border(1.dp, Color.Red).padding(8.dp)
        ) {
            BasicText(
                text = errorComponentText(node, exception),
                style = TextStyle(color = Color(0xFFB3261E)),
            )
        }
    }

    /** Fallback UI displayed when a child component ID cannot be resolved. */
    @Composable
    internal fun RenderErrorComponent(id: String, message: String) {
        if (missingComponent != null) {
            missingComponent.invoke(id, message)
            return
        }
        Box(
            modifier = Modifier.background(Color(0xFFFCE8E6)).border(1.dp, Color.Red).padding(8.dp)
        ) {
            BasicText(
                text = missingComponentText(id, message),
                style = TextStyle(color = Color(0xFFB3261E)),
            )
        }
    }

    /**
     * Renders a user-facing error message presentation for [node] if a validation check failed or
     * the node is in an error state.
     *
     * [Invariant] With no error message, draws the first WARNING or INFO check message in the
     * theme's `warning` colour instead; with neither, renders nothing (no-op). [Invariant] Colours
     * an error with [errorMessageColor]: the scope's theme's `error` token in the scope's mode.
     *
     * [Recipe]
     *
     * ```kotlin
     * scope.RenderErrorMessage(node, Modifier.padding(start = 16.dp, top = 4.dp))
     * ```
     */
    @Composable
    public fun RenderErrorMessage(node: ComponentNode, modifier: Modifier = Modifier) {
        val error = nodeErrorMessage(node)
        val message = error ?: checkResults(node).firstOrNull()?.message ?: return
        BasicText(
            text = message,
            modifier = modifier,
            style =
                TextStyle(
                    color = if (error != null) errorMessageColor() else warningMessageColor(),
                    fontSize = 12.sp,
                ),
        )
    }

    /**
     * The [theme]'s `warning` colour in this scope's mode ([themeMode]); a fixed amber when absent.
     */
    @Composable
    internal fun warningMessageColor(): Color =
        theme?.resolveColor("warning", themeMode().isDark()) ?: Color(0xFF8A3B00)

    /**
     * The [theme]'s `error` colour in this scope's mode ([themeMode]); [Color(0xFFB3261E)] when
     * absent.
     */
    @Composable
    internal fun errorMessageColor(): Color =
        theme?.resolveColor("error", themeMode().isDark()) ?: Color(0xFFB3261E)

    /**
     * Creates a stable action trigger lambda. When invoked, it constructs and sends an A2UI Action
     * message containing only the explicitly declared context bindings, or routes a `functionCall`
     * action.
     *
     * [Invariant] A `functionCall` action is sent to the agent as `callAgentFunction` when the
     * renderer does not implement the function and no held catalog declares it `agentOnly` or
     * requires a user activation without one, and its result is awaited (see [ImperativeRun]). A
     * function registered on the host runs only when [userActivated]; an `agentOnly` one is
     * refused. A refusal sends the agent one `EXPRESSION_ERROR` for the surface. [Invariant]
     * [userActivated] says the returned lambda is invoked only from the handler of the user's own
     * input. It comes from compiled code alone (a generated renderer passes it for a parameter
     * carrying `@SduiUserGesture`; the `clickable` modifier op passes it; the basic `Text` passes
     * it from a Markdown link's click listener); no key in the action JSON is read for it.
     * [Anti-Pattern] Passing `userActivated = true` for a lambda invoked from composition, an
     * effect, a timer or a load callback: it lets the agent open a confirmation prompt, or run a
     * local function, without a gesture. [Invariant] Arguments, `event.context` values and
     * `event.userMessage` are resolved when the action is invoked, by [ImperativeRun]: a call
     * routed to the agent in one of them is sent anew, never shared and never read from the cache,
     * and awaited. The `event.context` entries resolve in declared order, then the `userMessage`,
     * and the event is sent only after every one has settled; when one fails, one error is sent for
     * it and the event is not sent. An entry that breaks the reserved-key grammar is an
     * `EXPRESSION_ERROR` naming it. The action runs on the caller's thread until the first call
     * suspends it, and goes on from the thread that completes the call. [Invariant] An `event`
     * action is fire-and-forget: it carries the resolved `event.userMessage` (omitted when the
     * event declares none or it resolves to nothing) and is sent through the host's transport,
     * falling back to the surface's. Nothing awaits a reply; the agent answers with ordinary
     * messages such as `updateDataModel`. [Invariant] An `event` needs a name: with none (no `name`
     * key, `name: null`, a JSON-null or array action) or with a `userMessage` that resolves to
     * something other than a string or nothing, invoking the lambda sends no Action and sends the
     * agent one `INVALID_ACTION` for the surface, each time it is invoked (also when the
     * `userMessage` is a call the agent answered with such a value); building the lambda sends
     * nothing. A number or boolean name keeps its text. A `functionCall` action whose local handler
     * throws sends the agent one `EXECUTION_ERROR` for the surface; one whose call to the agent
     * failed sends one `EXPRESSION_ERROR` for it. [Invariant] Before it is sent, an `event` action
     * passes the interceptors installed with [WithActionInterceptor], innermost first, then the
     * host's [SurfaceHost.actionInterceptors] in list order; each receives the previous one's
     * result, and the first `null` sends nothing. An interceptor that throws sends nothing and is
     * reported once, except a `CancellationException`, which leaves the returned lambda unreported.
     * With none installed the built message is sent untouched. A `functionCall` action passes no
     * interceptor. [Invariant] From a leaving child's scope (RFC-0006 §6.5) it returns a lambda
     * that does nothing, whatever the action.
     *
     * [metadata] is the dispatch metadata of an `event` action: a copy of it is the sent
     * `Action.metadata`, set before the interceptors run, so an interceptor may replace it. A
     * `functionCall` action ignores it. [Anti-Pattern] Passing a surface's [SurfaceState.metadata]:
     * it may hold the theme, which is not exempt here, and an invalid value throws, during
     * composition when called there. [Invariant] It is judged here, when `action` is called, as
     * [SurfaceState.setComponentMetadata] judges metadata: a fault throws and no lambda exists.
     *
     * @throws IllegalArgumentException when [metadata] has more than 16 extensions, a key that is
     *   not a UAX #31 identifier or starts with `@`, or an entry over 4096 characters or deeper
     *   than `MAX_JSON_DEPTH`.
     */
    public fun action(
        node: ComponentNode,
        prop: String,
        customActionObj: JsonObject? = null,
        userActivated: Boolean = false,
        metadata: A2uiMetadata? = null,
    ): () -> Unit {
        val dispatchMetadata = requireValidMetadata(metadata, null, state.surfaceId)
        if (leavingData != null) return {}
        val effectiveNode = resolveEffectiveNode(node)
        val actionJson = customActionObj ?: effectiveNode[prop] ?: return {}

        // Case 1: functionCall
        val actionObj = actionJson as? JsonObject
        if (actionObj != null && actionObj.containsKey("functionCall")) {
            val fnObj = actionObj["functionCall"] as? JsonObject
            val call =
                (fnObj?.get(A2uiMessageSerializer.KEY_CALL) as? JsonPrimitive)
                    ?.takeIf { it.isString }
                    ?.content
            val args = fnObj?.get("args") as? JsonObject ?: JsonObject(emptyMap())

            val catalogId =
                (fnObj?.get("catalogId") as? JsonPrimitive)?.takeIf { it.isString }?.content

            return {
                val host = state.host
                if (call == null || host == null) {
                    SduiDiagnostics.report(
                        "AnySDUI: action function call on component '${echoedId(node.id)}' has no name or no host to route it; nothing ran."
                    )
                } else {
                    val invocation = buildJsonObject {
                        put(A2uiMessageSerializer.KEY_CALL, call)
                        put("args", args)
                        catalogId?.let { put("catalogId", it) }
                    }
                    startImperative(host, userActivated, outbound = false) { run ->
                        run.evaluate(invocation)
                    }
                }
            }
        }

        // Case 2: Event action
        val eventObj = actionObj?.get("event") as? JsonObject ?: actionObj
        val actionName: String? =
            when {
                eventObj != null ->
                    (eventObj["name"] as? JsonPrimitive)?.takeUnless { it is JsonNull }
                else -> (actionJson as? JsonPrimitive)?.takeUnless { it is JsonNull }
            }?.content

        val userMessageBinding = eventObj?.get("userMessage")

        return lambda@{
            if (actionName == null) {
                reportActionError(
                    "Action on component '${echoedId(effectiveNode.id)}' has no event name; nothing was sent."
                )
                return@lambda
            }
            startImperative(state.host, userActivated, outbound = true) { run ->
                val contextMap = linkedMapOf<String, JsonElement>()
                when (val explicitContext = eventObj?.get("context")) {
                    is JsonObject -> {
                        for ((key, valueElement) in explicitContext) {
                            // Entries resolve one after another, in declared order, so a later
                            // call is sent only once the earlier one has answered.
                            val fault = (valueElement as? JsonObject)?.let { reservedKeyFault(it) }
                            if (fault != null) {
                                run.refuse(
                                    "Action event context entry '${echoedId(key)}' is invalid: ${reasonOf(fault)}."
                                )
                                return@startImperative
                            }
                            val resolved =
                                (run.evaluate(valueElement) as? ImperativeResult.Value)?.value
                                    ?: return@startImperative
                            if (resolved != JsonNull) contextMap[key] = resolved
                        }
                    }
                    is JsonArray -> {
                        explicitContext.forEach { item ->
                            when (item) {
                                is JsonPrimitive -> {
                                    val scopedPath = resolveScopedPath(item.content)
                                    val resolved = state.resolvePointer(scopedPath)
                                    if (resolved != null) {
                                        contextMap[scopedPath] = resolved
                                    }
                                }
                                is JsonObject -> {
                                    val path =
                                        (item[A2uiMessageSerializer.KEY_BINDING_PATH]
                                                as? JsonPrimitive)
                                            ?.content
                                    if (path != null) {
                                        val scopedPath = resolveScopedPath(path)
                                        val resolved = state.resolvePointer(scopedPath)
                                        if (resolved != null) {
                                            contextMap[scopedPath] = resolved
                                        }
                                    }
                                }
                                else -> {}
                            }
                        }
                    }
                    else -> {}
                }

                val resolvedMessage =
                    if (userMessageBinding == null) null
                    else
                        (run.evaluate(userMessageBinding) as? ImperativeResult.Value)?.value
                            ?: return@startImperative
                val userMessage =
                    when {
                        resolvedMessage == null || resolvedMessage is JsonNull -> null
                        resolvedMessage is JsonPrimitive && resolvedMessage.isString ->
                            resolvedMessage.content
                        else -> {
                            reportActionError(
                                "Action event userMessage on component '${echoedId(effectiveNode.id)}' is not a string; nothing was sent."
                            )
                            return@startImperative
                        }
                    }

                val actionMsg =
                    dev.fediim.anysdui.protocol.Action(
                        name = actionName,
                        surfaceId = state.surfaceId,
                        sourceComponentId = effectiveNode.id,
                        timestamp = getCurrentIsoTimestamp(),
                        context = JsonObject(contextMap),
                        userMessage = userMessage,
                        metadata = dispatchMetadata,
                    )

                sendThroughInterceptors(effectiveNode.id, actionMsg)
            }
        }
    }

    /**
     * Runs [body] for one invocation of an action: undispatched on the host's scope, so it runs on
     * the caller's thread until the first call routed to the agent suspends it, and resumes when
     * that call answers. A state with no host runs it on a scope of its own, which never suspends.
     * A throw other than a cancellation is only a diagnostic line.
     */
    private fun startImperative(
        host: SurfaceHost?,
        userActivated: Boolean,
        outbound: Boolean,
        body: suspend (ImperativeRun) -> Unit,
    ) {
        val launcher = host?.coroutineScope ?: CoroutineScope(SupervisorJob())
        var starting = true
        var thrown: CancellationException? = null
        launcher.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                body(ImperativeRun(host, state, this@RenderScope, userActivated, outbound))
            } catch (e: CancellationException) {
                // Before the first suspension the caller is still on the stack: it gets the
                // cancellation, as it did when the action ran there.
                if (starting) thrown = e else throw e
            } catch (e: Throwable) {
                SduiDiagnostics.report(
                    "AnySDUI: an action on surface '${echoedId(state.surfaceId)}' failed: ${e::class.simpleName}."
                )
            }
        }
        starting = false
        thrown?.let { throw it }
    }

    /** Why an event context entry breaks the reserved-key grammar, as a short phrase. */
    private fun reasonOf(fault: ReservedKeyFault): String =
        when (fault) {
            ReservedKeyFault.BOTH_RESERVED_KEYS -> "it has both @path and @call"
            ReservedKeyFault.UNKNOWN_KEY -> "it has an unknown @ key"
            ReservedKeyFault.PATH_WITH_OTHER_KEYS -> "@path has other keys beside it"
            ReservedKeyFault.CALL_WITH_OTHER_KEYS -> "@call has keys other than args and catalogId"
        }

    /** Tells the agent one `INVALID_ACTION` for this surface; the host's path when it has one. */
    private fun reportActionError(message: String) {
        val error = A2uiError.Surface(A2uiError.INVALID_ACTION, message, state.surfaceId)
        val host = state.host
        if (host != null) {
            host.emitError(error)
        } else {
            SduiDiagnostics.report("AnySDUI: [${error.code}] ${diagnosticText(message)}")
            state.transport?.send(error)
        }
    }

    /**
     * Sends an `event` action named [name] from [node], carrying [context] exactly as given.
     *
     * Unlike [action], no value in [context] is resolved: a `{"@path": ...}` or `{"@call": ...}`
     * object stays the literal data it is, so a caller can pass input it does not trust (a
     * sandboxed web app's tool arguments) without letting that input read the data model or run a
     * function. [Invariant] The message passes the interceptors installed with
     * [WithActionInterceptor], then the host's [SurfaceHost.actionInterceptors], as an `action`
     * event does, and the first `null` sends nothing. [Invariant] Does nothing from a leaving
     * child's scope (RFC-0006 §6.5). [Anti-Pattern] Do not call during composition; send from an
     * event handler. A name the agent has not declared is the caller's to refuse beforehand.
     */
    public fun sendEvent(node: ComponentNode, name: String, context: JsonObject) {
        if (leavingData != null) return
        sendThroughInterceptors(
            node.id,
            dev.fediim.anysdui.protocol.Action(
                name = name,
                surfaceId = state.surfaceId,
                sourceComponentId = node.id,
                timestamp = getCurrentIsoTimestamp(),
                context = context,
                userMessage = null,
            ),
        )
    }

    /**
     * Runs [actionMsg] through the scope's and the host's interceptors, then sends the result.
     * [sourceId] is only named in the diagnostic of an interceptor that throws.
     */
    private fun sendThroughInterceptors(
        sourceId: String,
        actionMsg: dev.fediim.anysdui.protocol.Action,
    ) {
        var outgoing: dev.fediim.anysdui.protocol.Action = actionMsg
        for (interceptor in actionInterceptors + state.host?.actionInterceptors.orEmpty()) {
            outgoing =
                try {
                    interceptor.intercept(outgoing)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    SduiDiagnostics.report(
                        "AnySDUI: an action interceptor failed for component '${ExpressionEvaluator.sanitize(sourceId, 64)}': ${ExpressionEvaluator.sanitize(e.message.orEmpty(), 64)}; nothing sent."
                    )
                    null
                } ?: return
        }

        (state.host?.transport ?: state.transport)?.send(outgoing)
    }

    // The two weight diagnostics, for the `weight` property and the `weight` op alike. Composition
    // repeats them on every pass and a payload chooses its component ids and the value, so each is
    // one fixed line per surface, said once (#1083).
    private fun reportUnusableWeight() =
        SduiDiagnostics.reportOnce(
            "AnySDUI: surface '${echoedId(state.surfaceId)}': a 'weight' that is not a finite number above zero is ignored"
        )

    private fun reportWeightOutsideRowAndColumn() =
        SduiDiagnostics.reportOnce(
            "AnySDUI: surface '${echoedId(state.surfaceId)}': a 'weight' outside a ColumnScope or RowScope is ignored"
        )

    /**
     * Builds a Modifier chain from the `ModifierOps` value at [prop].
     *
     * [Invariant] Never throws, with the one exception the other overload states (the `size` and
     * `sizeIn` ops read `LocalDensity`). A structurally malformed ops value is reported through
     * [SduiDiagnostics] and dropped, leaving the non-op modifiers (weight, accessibility) applied.
     * [Invariant] The list cap and the path budget of the other overload apply. [Anti-Pattern]
     * Generated renderers must not use this overload. Decode in the renderer's `runCatching` step
     * and pass the result, so a malformed value routes to `RenderErrorComponent` instead of
     * silently degrading to an unstyled component.
     */
    @Composable
    public fun modifier(node: ComponentNode, prop: String): Modifier {
        val effectiveNode = resolveEffectiveNode(node)
        val ops = rememberModifierOps(effectiveNode.id, effectiveNode[prop])
        return modifier(effectiveNode, ops)
    }

    /**
     * Builds a Modifier chain from already-decoded ops, in order.
     *
     * [Invariant] Never throws. Ops arrive structurally valid; an unresolvable colour token is
     * reported and its op skipped, while unresolvable shape and elevation tokens safely fall back
     * to [RectangleShape] and 0.dp. [Invariant] A padding side that is negative or NaN is drawn as
     * 0, and one above [MAX_LAYOUT_SIZE_DP] at that bound: Compose throws on a negative side and on
     * two opposite sides too large to add. [Invariant] A `size` or `sizeIn` dimension is drawn at
     * most [MAX_LAYOUT_SIZE_DP] dp and [MAX_LAYOUT_SIZE_PX] pixels. [Invariant] An `aspectRatio` is
     * drawn between 1 / [MAX_ASPECT_RATIO] and [MAX_ASPECT_RATIO], with each finite bound of the
     * component at most [MAX_ASPECT_RATIO_SIDE_PX] pixels; one that is not above zero is left out.
     * [Invariant] Applies the first [CatalogValidator.MAX_MODIFIER_OPS] ops of [ops] and ignores
     * the rest, reporting one diagnostic line once: a longer chain on one component overflows the
     * stack. [Invariant] Applies at most [MAX_PATH_MODIFIER_OPS] ops along one path from the root,
     * counting every call for every component placed above and for this one; a list is applied from
     * its first op up to that total and the rest is left out, with one diagnostic line once, and
     * the component and its children are still drawn. A call outside a placement (no `RenderRoot`,
     * `RenderChild` or `RenderChildren` above it) is bound by the list cap alone. [Anti-Pattern]
     * Calling this after the component has placed a child (`RenderChild`, `RenderChildren`): the
     * child was composed with the count before this call and is over the budget until the next
     * composition. Build every chain first, as the generated renderers do. [Invariant] The one
     * exception to "never throws": the `size` and `sizeIn` ops read `LocalDensity`, so composing
     * one where no density is provided throws. Every host that draws provides it; a bare test
     * composition must. [Invariant] A `weight`, property or op, that is not a finite number above
     * zero, or that is outside a row and a column, is not applied and is reported in one fixed line
     * per surface, said once: the line names the surface and no component or value. A property
     * `weight` that is zero by [isZeroWeight] is CSS flex-grow 0: not applied and not reported, in
     * any scope. [Invariant] Maps the node's `accessibility`: with a `label` and a `description`,
     * `contentDescription` is `"<label>, <description>"` and no `stateDescription` is set; a
     * `label` alone is the `contentDescription`; a `description` alone is the `stateDescription`,
     * so on Android it still replaces a toggle's On/Off. An empty `label` or `description` counts
     * as absent. `live` `polite`/`assertive` maps to a live region (`off` or any other value sets
     * none), and `hidden` resolving to `true` to a cleared subtree hidden from accessibility
     * services. [Invariant] Resolves the node for model and transient states. With a `motion`
     * transition for the component, a change of the active states plays the op chain from the old
     * chain to the new one (RFC-0006 MD-3): fields interpolate per op key, an op a state adds or
     * removes appears from and leaves towards its identity, and the node's own ops, the first
     * render and a change that is not of the states snap. Semantics, `clickable.enabled` and
     * hit-testing take the new state in the frame it changes, whatever the appearance is still
     * doing. [Invariant] Inside the `weight` it applies the enter of the placement, when the
     * placement is a child entering a Column or Row (see [RenderChildren]): alpha, scale, slide and
     * size are drawn and measured per frame, and a component that calls this for several elements
     * animates each; a component that never calls it appears at once. [Invariant] A `graphicsLayer`
     * is drawn with its elevation at least 0, its alpha in 0..1 and a camera distance above 0, so
     * it never throws; its translations and shadow elevation are read in dp and need
     * `LocalDensity`.
     */
    @Composable
    public fun modifier(node: ComponentNode, ops: List<ModifierOp>): Modifier {
        val nodeInteractionSource = interactionSource(node)

        val baseNode = if (node is EffectiveComponentNode) node.rawNode else node
        val activeStates = currentActiveStates(baseNode)
        val effectiveNode = resolveEffectiveNode(baseNode, activeStates)

        // What the path has room for: the transition below must not build a chain these then cut.
        val cap = CatalogValidator.MAX_MODIFIER_OPS
        val path = LocalPathModifierOps.current
        // What this call applied when it was last composed, so that composing it again counts it
        // once.
        val counted = remember(path) { intArrayOf(0) }
        val pathRoom =
            if (path == null) Int.MAX_VALUE
            else (MAX_PATH_MODIFIER_OPS - path.above - (path.count - counted[0])).coerceAtLeast(0)
        val effectiveOps = transitionOps(baseNode, activeStates, ops, minOf(cap, pathRoom))

        var current: Modifier = Modifier
        val columnScope = LocalColumnScope.current
        val rowScope = LocalRowScope.current
        val boxScope = LocalBoxScope.current

        // 1. Direct weight property (A2UI standard basic-catalog property)
        // A weight that is there and is no number is NaN, so that it is reported like any other
        // unusable weight.
        val directWeight =
            (effectiveNode["weight"] as? JsonPrimitive)
                ?.takeIf { it !is JsonNull }
                ?.let { it.decimalOrNull()?.toFloat() ?: Float.NaN }
        if (directWeight != null) {
            when {
                // Flex-grow 0: no weight, and nothing to report (#546).
                isZeroWeight(directWeight) -> Unit
                !isUsableWeight(directWeight) -> reportUnusableWeight()
                columnScope != null -> with(columnScope) { current = current.weight(directWeight) }
                rowScope != null -> with(rowScope) { current = current.weight(directWeight) }
                else -> reportWeightOutsideRowAndColumn()
            }
        }

        // 1b. The enter this placement plays in a child list (RFC-0006 MD-5), inside the weight, so
        // `weight` and `align` still reach the container.
        val enterMotion = LocalEnterMotion.current
        if (enterMotion != null) {
            val run = enterMotion.run
            current =
                current.childMotion(
                    enterMotion.presets,
                    enterMotion.vertical,
                    entering = true,
                    start = 1f,
                    dropped = { false },
                    progress = { run.effects.floatValue },
                )
        }

        // 2. Direct accessibility semantics (A2UI ComponentCommon standard property)
        val accessibilityObj = effectiveNode["@accessibility"] as? JsonObject
        if (accessibilityObj != null) {
            val a11yLabel =
                (resolveValue(accessibilityObj["label"]) as? JsonPrimitive)?.content?.ifEmpty {
                    null
                }
            val a11yDescription =
                (resolveValue(accessibilityObj["description"]) as? JsonPrimitive)
                    ?.content
                    ?.ifEmpty {
                        null
                    }
            val a11yLive =
                when (
                    (accessibilityObj["live"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                ) {
                    "polite" -> LiveRegionMode.Polite
                    "assertive" -> LiveRegionMode.Assertive
                    else -> null
                }
            if (a11yLabel != null || a11yDescription != null || a11yLive != null) {
                current = current.semantics {
                    when {
                        a11yLabel != null && a11yDescription != null ->
                            contentDescription = "$a11yLabel, $a11yDescription"
                        a11yLabel != null -> contentDescription = a11yLabel
                        a11yDescription != null -> stateDescription = a11yDescription
                    }
                    if (a11yDescription != null)
                        this[A2uiAccessibilityDescription] = a11yDescription
                    if (a11yLive != null) liveRegion = a11yLive
                }
            }
            if (resolveBooleanValue(accessibilityObj["hidden"]) == true) {
                current = current.clearAndSetSemantics { hideFromAccessibility() }
            }
        }

        // 2b. Direct error semantics (A2UI validation error state and message)
        val errorMessage = nodeErrorMessage(effectiveNode)
        if (errorMessage != null || SduiState.ERROR in activeStates) {
            current = current.semantics {
                this[SemanticsProperties.Error] = errorMessage ?: "Invalid value"
            }
        }

        // 3. Decoded ModifierOps, applied in the order the payload declared them. No more than
        // STRICT accepts: a long chain on one component overflows the stack while the frame is
        // drawn (#1072).
        val appliedOps =
            if (effectiveOps.size > cap) {
                // No id in the line: it is remembered, and a payload chooses its ids.
                SduiDiagnostics.reportOnce(
                    "AnySDUI: a component has more than $cap modifier ops; the renderer applies the first $cap"
                )
                effectiveOps.subList(0, cap)
            } else {
                effectiveOps
            }
        // No more than the path has room for: nested components add up to one chain of nested nodes
        // while the frame is drawn, whichever component holds the ops (#1075).
        val drawnOps =
            if (path == null) {
                appliedOps
            } else {
                val kept =
                    if (appliedOps.size > pathRoom) {
                        // No id in the line: it is remembered, and a payload chooses its ids.
                        SduiDiagnostics.reportOnce(
                            "AnySDUI: a component is past $MAX_PATH_MODIFIER_OPS modifier ops along one path from the root; " +
                                "the renderer applies the ops up to that total"
                        )
                        // Composed again when another call of this component gives ops back
                        // (#1083).
                        path.awaitRoom()
                        appliedOps.subList(0, pathRoom)
                    } else {
                        appliedOps
                    }
                path.add(kept.size - counted[0])
                counted[0] = kept.size
                kept
            }
        if (path != null) {
            DisposableEffect(path) {
                onDispose {
                    path.add(-counted[0])
                    counted[0] = 0
                }
            }
        }
        drawnOps.forEach { op ->
            current =
                when (op) {
                    is ModifierOp.Padding -> {
                        val all = op.all
                        when {
                            // Compose throws on a negative side, and on two opposite sides too
                            // large to add (#1069).
                            all != null -> current.padding(boundedLengthDp(all).dp)
                            op.horizontal != null || op.vertical != null ->
                                current.padding(
                                    horizontal = boundedLengthDp(op.horizontal).dp,
                                    vertical = boundedLengthDp(op.vertical).dp,
                                )
                            else ->
                                current.padding(
                                    start = boundedLengthDp(op.start).dp,
                                    top = boundedLengthDp(op.top).dp,
                                    end = boundedLengthDp(op.end).dp,
                                    bottom = boundedLengthDp(op.bottom).dp,
                                )
                        }
                    }

                    is ModifierOp.FillMaxWidth -> current.fillMaxWidth(op.fraction)
                    is ModifierOp.FillMaxHeight -> current.fillMaxHeight(op.fraction)
                    is ModifierOp.FillMaxSize -> current.fillMaxSize(op.fraction)

                    is ModifierOp.Size -> {
                        // Bounded: Compose throws while measuring a size past what a Constraints
                        // holds (#1069).
                        val density = LocalDensity.current.density
                        val width = op.width?.let { boundedSizeDp(it, density) }
                        val height = op.height?.let { boundedSizeDp(it, density) }
                        when {
                            width != null && height != null -> current.size(width.dp, height.dp)
                            width != null -> current.width(width.dp)
                            height != null -> current.height(height.dp)
                            else -> current
                        }
                    }

                    is ModifierOp.SizeIn -> {
                        val density = LocalDensity.current.density
                        fun bounded(value: Float?): Dp =
                            value?.let { boundedSizeDp(it, density).dp } ?: Dp.Unspecified
                        current.sizeIn(
                            minWidth = bounded(op.minWidth),
                            maxWidth = bounded(op.maxWidth),
                            minHeight = bounded(op.minHeight),
                            maxHeight = bounded(op.maxHeight),
                        )
                    }

                    is ModifierOp.WrapContentWidth ->
                        current.wrapContentWidth(
                            align = parseHorizontalAlignment(op.align),
                            unbounded = op.unbounded,
                        )

                    is ModifierOp.WrapContentHeight ->
                        current.wrapContentHeight(
                            align = parseVerticalAlignment(op.align),
                            unbounded = op.unbounded,
                        )

                    is ModifierOp.WrapContentSize ->
                        current.wrapContentSize(
                            align = parseAlignment(op.align),
                            unbounded = op.unbounded,
                        )

                    // Bounded: Compose throws while measuring a size of that ratio that a
                    // Constraints cannot hold, and for a ratio that is not above zero (#1072).
                    is ModifierOp.AspectRatio ->
                        if (op.ratio > 0f) {
                            current
                                .then(AspectRatioBounds)
                                .aspectRatio(
                                    ratio =
                                        op.ratio.coerceIn(1f / MAX_ASPECT_RATIO, MAX_ASPECT_RATIO),
                                    matchHeightConstraintsFirst = op.matchHeightConstraintsFirst,
                                )
                        } else {
                            current
                        }

                    is ModifierOp.Offset -> current.offset(x = op.x.dp, y = op.y.dp)

                    is ModifierOp.Rotate -> current.rotate(op.degrees)

                    is ModifierOp.Scale -> current.scale(scaleX = op.scaleX, scaleY = op.scaleY)

                    is ModifierOp.Alpha -> current.alpha(op.alpha)

                    is ModifierOp.Clip -> {
                        val shape = resolveShapeSpec(op.shape)
                        current.clip(shape)
                    }

                    is ModifierOp.Shadow -> {
                        val elevationDp = resolveElevationSpec(op.elevation)
                        val shape = op.shape?.let { resolveShapeSpec(it) } ?: RectangleShape
                        val ambient =
                            op.ambientColor?.let { resolveColorSpec(it) } ?: DefaultShadowColor
                        val spot = op.spotColor?.let { resolveColorSpec(it) } ?: DefaultShadowColor
                        current.shadow(
                            elevation = elevationDp,
                            shape = shape,
                            clip = op.clip,
                            ambientColor = ambient,
                            spotColor = spot,
                        )
                    }

                    is ModifierOp.GraphicsLayer -> current.then(graphicsLayerModifier(op))

                    is ModifierOp.Border -> {
                        val shape = op.shape?.let { resolveShapeSpec(it) } ?: RectangleShape
                        val brush = op.brush?.let { resolveBrushSpec(it) }
                        if (brush != null) {
                            current.border(width = op.width.dp, brush = brush, shape = shape)
                        } else {
                            val color = op.color?.let { resolveColorSpec(it) }
                            if (color != null) {
                                current.border(width = op.width.dp, color = color, shape = shape)
                            } else {
                                current
                            }
                        }
                    }

                    is ModifierOp.Background -> {
                        val shape = op.shape?.let { resolveShapeSpec(it) } ?: RectangleShape
                        val brush = op.brush?.let { resolveBrushSpec(it) }
                        if (brush != null) {
                            current.background(brush = brush, shape = shape)
                        } else {
                            val color = op.color?.let { resolveColorSpec(it) }
                            if (color != null) current.background(color = color, shape = shape)
                            else current
                        }
                    }

                    is ModifierOp.Clickable -> {
                        val onClickAction =
                            action(
                                effectiveNode,
                                prop = "",
                                customActionObj = op.action,
                                userActivated = true,
                            )
                        val role = parseRole(op.role)
                        val source =
                            nodeInteractionSource ?: remember { MutableInteractionSource() }
                        if (op.indication == "none") {
                            current.clickable(
                                interactionSource = source,
                                indication = null,
                                enabled = op.enabled,
                                role = role,
                                onClick = onClickAction,
                            )
                        } else {
                            current.clickable(
                                interactionSource = source,
                                indication = LocalIndication.current,
                                enabled = op.enabled,
                                role = role,
                                onClick = onClickAction,
                            )
                        }
                    }

                    is ModifierOp.Weight ->
                        when {
                            !isUsableWeight(op.weight) -> {
                                reportUnusableWeight()
                                current
                            }
                            columnScope != null ->
                                with(columnScope) { current.weight(op.weight, op.fill) }
                            rowScope != null ->
                                with(rowScope) { current.weight(op.weight, op.fill) }
                            else -> {
                                reportWeightOutsideRowAndColumn()
                                current
                            }
                        }

                    is ModifierOp.AlignHorizontally -> {
                        val alignment =
                            when (op.alignment) {
                                "Start" -> Alignment.Start
                                "CenterHorizontally" -> Alignment.CenterHorizontally
                                "End" -> Alignment.End
                                else -> null
                            }
                        if (columnScope != null && alignment != null) {
                            with(columnScope) { current.align(alignment) }
                        } else {
                            reportAlignSkipped(
                                "alignHorizontally",
                                "ColumnScope",
                                columnScope == null,
                                op.alignment,
                                node,
                            )
                            current
                        }
                    }

                    is ModifierOp.AlignVertically -> {
                        val alignment =
                            when (op.alignment) {
                                "Top" -> Alignment.Top
                                "CenterVertically" -> Alignment.CenterVertically
                                "Bottom" -> Alignment.Bottom
                                else -> null
                            }
                        if (rowScope != null && alignment != null) {
                            with(rowScope) { current.align(alignment) }
                        } else {
                            reportAlignSkipped(
                                "alignVertically",
                                "RowScope",
                                rowScope == null,
                                op.alignment,
                                node,
                            )
                            current
                        }
                    }

                    is ModifierOp.Align -> {
                        val alignment =
                            when (op.alignment) {
                                "TopStart" -> Alignment.TopStart
                                "TopCenter" -> Alignment.TopCenter
                                "TopEnd" -> Alignment.TopEnd
                                "CenterStart" -> Alignment.CenterStart
                                "Center" -> Alignment.Center
                                "CenterEnd" -> Alignment.CenterEnd
                                "BottomStart" -> Alignment.BottomStart
                                "BottomCenter" -> Alignment.BottomCenter
                                "BottomEnd" -> Alignment.BottomEnd
                                else -> null
                            }
                        if (boxScope != null && alignment != null) {
                            with(boxScope) { current.align(alignment) }
                        } else {
                            reportAlignSkipped(
                                "align",
                                "BoxScope",
                                boxScope == null,
                                op.alignment,
                                node,
                            )
                            current
                        }
                    }

                    is ModifierOp.ZIndex -> current.zIndex(op.z)

                    is ModifierOp.TestTag -> current.testTag(op.tag)

                    is ModifierOp.Unknown -> {
                        SduiDiagnostics.report(
                            "AnySDUI: ignoring unknown modifier op '${echoedId(op.type)}' on component '${echoedId(node.id)}'."
                        )
                        current
                    }
                }
        }
        return current
    }

    @Composable
    private fun resolveShapeSpec(spec: ShapeSpec): Shape =
        when (spec) {
            is ShapeSpec.Circle -> CircleShape
            is ShapeSpec.Rectangle -> RectangleShape
            is ShapeSpec.RoundedCorner -> {
                val all = spec.all
                // A negative corner throws when the outline is made, while drawing (#1069).
                if (all != null) {
                    RoundedCornerShape(boundedLengthDp(all).dp)
                } else {
                    RoundedCornerShape(
                        topStart = boundedLengthDp(spec.topStart).dp,
                        topEnd = boundedLengthDp(spec.topEnd).dp,
                        bottomEnd = boundedLengthDp(spec.bottomEnd).dp,
                        bottomStart = boundedLengthDp(spec.bottomStart).dp,
                    )
                }
            }
            is ShapeSpec.Token -> {
                val theme = LocalThemeSpec.current
                val themeShape = theme?.resolveShape(spec.token)
                if (themeShape != null) {
                    themeShape
                } else {
                    resourceResolver?.resolveShape(spec.token)
                        ?: when (spec.token.lowercase()) {
                            "extrasmall",
                            "extra-small",
                            "xs" -> RoundedCornerShape(4.dp)
                            "small",
                            "sm" -> RoundedCornerShape(8.dp)
                            "medium",
                            "md" -> RoundedCornerShape(12.dp)
                            "large",
                            "lg" -> RoundedCornerShape(16.dp)
                            "extralarge",
                            "extra-large",
                            "xl" -> RoundedCornerShape(28.dp)
                            "circle" -> CircleShape
                            else -> {
                                SduiDiagnostics.unresolvedToken(
                                    "shape",
                                    spec.token,
                                    "a shape token declared by the active catalog",
                                    "falling back to RectangleShape",
                                )
                                RectangleShape
                            }
                        }
                }
            }
        }

    @Composable
    internal fun resolveElevationSpec(spec: ElevationSpec): Dp =
        when (spec) {
            is ElevationSpec.Literal -> spec.value.dp
            is ElevationSpec.Token -> {
                val theme = LocalThemeSpec.current
                val themeElevation = theme?.resolveElevation(spec.token)
                if (themeElevation != null) {
                    themeElevation
                } else {
                    resourceResolver?.resolveElevation(spec.token)
                        ?: when (spec.token.lowercase()) {
                            "level0" -> 0.dp
                            "level1" -> 1.dp
                            "level2" -> 3.dp
                            "level3" -> 6.dp
                            "level4" -> 8.dp
                            "level5" -> 12.dp
                            else -> {
                                SduiDiagnostics.unresolvedToken(
                                    "elevation",
                                    spec.token,
                                    "an elevation token declared by the active catalog",
                                    "falling back to 0.dp",
                                )
                                0.dp
                            }
                        }
                }
            }
        }

    @Composable
    private fun resolveBrushSpec(spec: BrushSpec): Brush? =
        when (spec) {
            is BrushSpec.Solid -> {
                val color = resolveColorSpec(spec.color)
                if (color != null) SolidColor(color) else null
            }
            is BrushSpec.LinearGradient -> {
                val colors = spec.colors.mapNotNull { resolveColorSpec(it) }
                val angle = spec.angleDegrees
                if (colors.isEmpty()) null
                else if (colors.size == 1) SolidColor(colors.first())
                else if (
                    angle != null &&
                        spec.startX == null &&
                        spec.startY == null &&
                        spec.endX == null &&
                        spec.endY == null
                ) {
                    val stops = spec.stops
                    AngleLinearGradientBrush(
                        colors = colors,
                        stops = stops?.takeIf { it.size == colors.size },
                        angleDegrees = angle,
                    )
                } else {
                    val start =
                        if (spec.startX != null || spec.startY != null) {
                            androidx.compose.ui.geometry.Offset(
                                spec.startX ?: 0f,
                                spec.startY ?: 0f,
                            )
                        } else {
                            androidx.compose.ui.geometry.Offset.Zero
                        }
                    val end =
                        if (spec.endX != null || spec.endY != null) {
                            androidx.compose.ui.geometry.Offset(
                                spec.endX ?: Float.POSITIVE_INFINITY,
                                spec.endY ?: Float.POSITIVE_INFINITY,
                            )
                        } else {
                            androidx.compose.ui.geometry.Offset.Infinite
                        }
                    val stops = spec.stops
                    if (stops != null && stops.size == colors.size) {
                        val colorStops = stops.zip(colors).toTypedArray()
                        Brush.linearGradient(colorStops = colorStops, start = start, end = end)
                    } else {
                        Brush.linearGradient(colors = colors, start = start, end = end)
                    }
                }
            }
            is BrushSpec.RadialGradient -> {
                val colors = spec.colors.mapNotNull { resolveColorSpec(it) }
                if (colors.isEmpty()) null
                else if (colors.size == 1) SolidColor(colors.first())
                else {
                    val center =
                        if (spec.centerX != null || spec.centerY != null) {
                            androidx.compose.ui.geometry.Offset(
                                spec.centerX ?: 0f,
                                spec.centerY ?: 0f,
                            )
                        } else {
                            androidx.compose.ui.geometry.Offset.Unspecified
                        }
                    val radius = spec.radius ?: Float.POSITIVE_INFINITY
                    val stops = spec.stops
                    if (stops != null && stops.size == colors.size) {
                        val colorStops = stops.zip(colors).toTypedArray()
                        Brush.radialGradient(
                            colorStops = colorStops,
                            center = center,
                            radius = radius,
                        )
                    } else {
                        Brush.radialGradient(colors = colors, center = center, radius = radius)
                    }
                }
            }
            is BrushSpec.SweepGradient -> resolveSweepGradientBrush(spec)
            is BrushSpec.CustomShader -> resolveCustomShaderBrush(spec)
            is BrushSpec.Shader -> resolveShaderBrush(spec)
            is BrushSpec.MeshGradient -> resolveMeshGradientBrush(spec)
        }

    /**
     * Resolves a dimension specification to a Compose [Dp].
     *
     * [Invariant] Never throws. Resolves literal dp or queries [LocalThemeSpec] before
     * [ResourceResolver.resolveDimen] with fallback to 0.dp.
     */
    @Composable
    public fun dp(spec: DimenSpec): Dp =
        when (spec) {
            is DimenSpec.Literal -> spec.value.dp
            is DimenSpec.Token -> {
                val theme = LocalThemeSpec.current
                val themeDimen = theme?.resolveDimen(spec.token)
                if (themeDimen != null) {
                    themeDimen
                } else {
                    resourceResolver?.resolveDimen(spec.token)
                        ?: when (spec.token.lowercase()) {
                            "xs",
                            "extra-small",
                            "extrasmall" -> 4.dp
                            "sm",
                            "small" -> 8.dp
                            "md",
                            "medium" -> 12.dp
                            "lg",
                            "large" -> 16.dp
                            "xl",
                            "extra-large",
                            "extralarge" -> 24.dp
                            "xxl",
                            "extra-extra-large",
                            "extraextralarge" -> 32.dp
                            else -> {
                                SduiDiagnostics.unresolvedToken(
                                    "dimen",
                                    spec.token,
                                    "a dimen token declared by the active catalog",
                                    "falling back to 0.dp",
                                )
                                0.dp
                            }
                        }
                }
            }
        }

    /**
     * Resolves a shape specification to a Compose [Shape].
     *
     * [Invariant] Never throws. Resolves geometric shapes or queries [LocalThemeSpec] before
     * [ResourceResolver.resolveShape] with fallback to RectangleShape. [Invariant] A literal corner
     * radius that is negative or NaN is drawn as 0, and one above [MAX_LAYOUT_SIZE_DP] at that
     * bound: Compose throws on a negative one while drawing.
     */
    @Composable public fun shape(spec: ShapeSpec): Shape = resolveShapeSpec(spec)

    /**
     * Resolves a border specification to a Compose [BorderStroke].
     *
     * [Invariant] Never throws. Resolves width with brush or color, falling back to Transparent if
     * unresolved.
     */
    @Composable
    public fun border(spec: BorderSpec): BorderStroke {
        val width = spec.width.dp
        val b = spec.brush?.let { resolveBrushSpec(it) }
        if (b != null) {
            return BorderStroke(width, b)
        }
        val c = spec.color?.let { resolveColorSpec(it) } ?: Color.Transparent
        return BorderStroke(width, c)
    }

    /**
     * Resolves a brush specification to a Compose [Brush].
     *
     * [Invariant] Never throws. Returns [SolidColor] with [Color.Unspecified] if brush cannot be
     * resolved. [Invariant] A linear gradient with an `angleDegrees` and none of `startX`,
     * `startY`, `endX` and `endY` follows the CSS `linear-gradient(<angle>)` convention: 0 points
     * up, 90 points right, angles grow clockwise, and the first and last stops fall on the corners.
     * With any of the four set the angle is ignored; with none of the five set it runs from
     * top-left to bottom-right. [Invariant] A shader brush on a platform that cannot run shaders
     * resolves to its fallback color or a gradient of its colors, and reports one diagnostic; a
     * custom source shader does so unless the host allows it and the platform compiles it.
     * [Invariant] A mesh gradient brush whose color does not resolve is transparent at that vertex,
     * and past 8 mesh brushes on one surface it resolves to a linear gradient of its first and last
     * colors.
     */
    @Composable
    public fun brush(spec: BrushSpec): Brush =
        resolveBrushSpec(spec) ?: SolidColor(Color.Unspecified)

    /**
     * Resolves a text style specification carrying base typography token and font/styling overrides
     * to Compose [TextStyle].
     *
     * [Invariant] Never throws. Base style defaults to [TextStyle.Default] if not resolved.
     * [Invariant] A `lineHeight` that is negative or NaN is left out of the style: Compose throws
     * on it.
     */
    @Composable
    public fun textStyle(spec: TextStyleSpec): TextStyle {
        val base = spec.base
        var style =
            if (base != null) {
                val theme = LocalThemeSpec.current
                val themeTypography = theme?.resolveTypography(base)
                if (themeTypography != null) {
                    themeTypography
                } else {
                    val resolved = resourceResolver?.resolveTypography(base)
                    if (resolved == null) {
                        SduiDiagnostics.unresolvedToken(
                            "typography",
                            base,
                            "a typography token declared by the active catalog",
                            "falling back to TextStyle.Default",
                        )
                        TextStyle.Default
                    } else {
                        resolved
                    }
                }
            } else {
                TextStyle.Default
            }

        spec.color?.let { colorSpec ->
            val c = resolveColorSpec(colorSpec)
            if (c != null) {
                style = style.copy(color = c)
            }
        }
        spec.fontSize?.let { style = style.copy(fontSize = it.sp) }
        spec.fontWeight?.let { weight ->
            val fontWeight = fontWeightOrNull(weight)
            if (fontWeight != null) style = style.copy(fontWeight = fontWeight)
            else SduiDiagnostics.report("AnySDUI: fontWeight $weight is outside 1..1000; ignored.")
        }
        // Compose throws on a negative line height (#1069).
        spec.lineHeight?.takeIf { it >= 0f }?.let { style = style.copy(lineHeight = it.sp) }
        spec.letterSpacing?.let { style = style.copy(letterSpacing = it.sp) }
        spec.fontFamily?.let { style = style.copy(fontFamily = parseFontFamily(it)) }
        spec.textAlign?.let { alignStr ->
            parseTextAlign(alignStr)?.let { style = style.copy(textAlign = it) }
        }
        spec.textDecoration?.let { decStr ->
            parseTextDecoration(decStr)?.let { style = style.copy(textDecoration = it) }
        }

        return style
    }

    /**
     * Resolves a decoded colour, or null when the op should be skipped.
     *
     * [Invariant] Returns null rather than `Color.Unspecified` for an unresolved token, because the
     * caller applies this to a draw modifier: `background(Color.Unspecified)` fails at draw time,
     * which no headless composition test could observe.
     */
    @Composable
    internal fun resolveColorSpec(spec: ColorSpec): Color? =
        when (spec) {
            is ColorSpec.Literal -> spec.color
            is ColorSpec.Token -> {
                val themeColor = resolveThemeColorOrNull(spec.token)
                if (themeColor != null) {
                    themeColor
                } else {
                    val resolved = resourceResolver?.resolveColor(spec.token)
                    if (resolved == null || resolved == Color.Unspecified) {
                        SduiDiagnostics.unresolvedToken(
                            "color",
                            spec.token,
                            "a colour token declared by the active catalog, or a #RRGGBB / #AARRGGBB literal",
                            "skipping the background op",
                        )
                        null
                    } else {
                        resolved
                    }
                }
            }
        }

    private fun reportAlignSkipped(
        opName: String,
        scopeName: String,
        scopeMissing: Boolean,
        alignment: String,
        node: ComponentNode,
    ) {
        val reason =
            if (scopeMissing) "it is outside a $scopeName"
            else "'${echoedId(alignment)}' is not a recognised alignment"
        SduiDiagnostics.report(
            "AnySDUI: skipping '$opName' on component '${echoedId(node.id)}' because $reason."
        )
    }
}
