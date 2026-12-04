@file:OptIn(ExperimentalAtomicApi::class, AnysduiInternalApi::class)

package dev.fediim.anysdui.runtime

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.fediim.anysdui.protocol.*
import dev.fediim.anysdui.runtime.DataModel.Companion.encodeSegment
import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ExpressionEvaluator
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.MAX_JSON_DEPTH
import dev.fediim.anysdui.validation.RegexStepBudget
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemePolicy
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.catalog.isUax31Identifier
import dev.fediim.anysdui.validation.componentIdOf
import dev.fediim.anysdui.validation.decodeThemeSpec
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.exceedsJsonDepth
import dev.fediim.anysdui.validation.validateThemeSpec
import dev.fediim.anysdui.validation.validateXrPanelSpec
import dev.fediim.anysdui.validation.validation.validateMetadataExtensionKeys
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Manages the client-side state of an active SDUI surface: an observable component map, root node
 * and one reactive [DataModel] tree, which recompose the UI as updates are applied.
 *
 * [Invariant] The implicit root container `Surface {child: "root"}` that `createSurface`
 * instantiates is never stored in [components]; the node with id `root` is the top of the stored
 * tree. [Invariant] On a host with [SurfaceHostLimits.maxRepaintsPerSecond] the agent's
 * `updateComponents` and `updateDataModel` are applied at once but published to [components],
 * [rootComponentId] and [dataModel] at most that many times a second; what Compose and every public
 * read here see trails the host's [SurfaceHost.apply] by up to one window.
 */
public class SurfaceState(
    /** The agent-chosen id of this surface; unique within its host. */
    public val surfaceId: String,
    catalogId: String?,
    /** Carries user actions to the agent; null makes the surface display-only. */
    public val transport: SduiTransport? = null,
    /** Lets a surface with no component named `root` take its first component as the root. */
    public val allowFallbackToFirstComponentAsRoot: Boolean = false,
    host: SurfaceHost? = null,
    /**
     * Most UTF-16 characters of the agent theme a `createSurface` may carry
     * ([SurfaceHost.maxThemeChars] for a state its host creates); a larger theme is dropped by
     * [apply].
     */
    internal val maxThemeChars: Int = SurfaceHost.DEFAULT_MAX_THEME_CHARS,
) {
    /**
     * Values of the function calls this surface routed to the agent; reset when the surface is
     * created or deleted.
     */
    internal val agentCallValues = AgentCallValues()

    /**
     * The checked `theme` per ThemeScope component id; a template's rows share one check.
     *
     * [Invariant] Read and written in composition only; dropped ids are pruned when the map is as
     * large as [components], so it never outgrows them.
     */
    internal val themeScopeEntries = HashMap<String, ThemeScopeEntry>()

    /**
     * The ThemeLayers of agent themes cached in [themeScopeEntries]; bounded by
     * [MAX_AGENT_THEME_LAYERS].
     *
     * [Invariant] Composition only. Falls when an entry is pruned or replaced; never reset
     * otherwise.
     */
    internal var agentThemeLayers: Int = 0

    /** Whether the one cap diagnostic of this surface was reported; never cleared. */
    internal var agentThemeLayerCapReported: Boolean = false

    /** The link waiting for the user's confirmation, or null; cleared on create and delete. */
    internal var pendingUrlHandOff: UrlHandOff? by mutableStateOf(null)

    /**
     * The default catalog of the latest `createSurface`, or null when the agent named none.
     * [Invariant] Observable and replaced on every applied `createSurface`. Nodes and calls that
     * name no `catalogId` resolve to it, in validation and in [CompositeCatalogRenderer] (RFC-0004
     * A.4).
     */
    public var catalogId: String? by mutableStateOf(catalogId)
        private set

    private val componentNodes = mutableStateMapOf<String, ComponentNode>()

    /**
     * Read-only view of component ID to ComponentNode.
     *
     * [Invariant] The published tree: on a throttled host it trails [SurfaceHost.apply] by up to
     * one window. [Invariant] A node is replaced only when its `props` differ; a component's
     * `@metadata` is not in `props` (see [componentMetadata]). [Anti-Pattern] A write observer of
     * this map runs inside the surface's stage lock: it must not write to or apply to this surface.
     */
    public val components: Map<String, ComponentNode> = componentNodes

    internal fun mutableComponentsForTest() = componentNodes.also { heldGraph = null }

    /** The host this state belongs to, or null for a standalone state; set by the host only. */
    public var host: SurfaceHost? = host
        internal set

    /** Observable root component ID, published with [components] and trailing like it. */
    public var rootComponentId: String? by mutableStateOf(null)
        private set

    /**
     * Observable, tree-structured JSON data model store, the reactive state of the screen. On a
     * throttled host it holds the published model, which trails [SurfaceHost.apply] by up to one
     * window. [Anti-Pattern] On a throttled host an observer of its `root` runs inside this
     * surface's stage lock and the model's write lock when a publication assigns it: it must not
     * write to this surface or apply a message to it.
     */
    public val dataModel: DataModel = DataModel()

    /**
     * Guards the staged changes below, [repaintWindowOpen] and their publication. A spin lock, as
     * the data model's write lock; lock order is this one, then the data model's.
     *
     * [Invariant] Nothing that calls out runs while it is held: no error emission, transport send,
     * diagnostics sink or message apply, and no coroutine launch. What runs under it is staging,
     * publication and the global write observers Compose calls on those writes. It is not
     * reentrant. [Anti-Pattern] A write observer of [components], [metadata] or [componentMetadata]
     * runs inside this lock: on the same thread it must not write to this surface, call a setter,
     * apply a message or read [heldComponents], or it spins forever.
     */
    private val stageLock = AtomicInt(0)

    /** Components applied and not yet published; guarded by [stageLock], like the next two. */
    private val stagedNodes = mutableMapOf<String, ComponentNode>()

    /** The root id applied and not yet published, or null. */
    private var stagedRootId: String? = null

    /**
     * Component metadata applied and not yet published, by component id; null clears. Guarded by
     * [stageLock].
     */
    private val stagedMetadata = mutableMapOf<String, A2uiMetadata?>()

    /** Metadata changes written and not yet delivered to the listeners; guarded by [stageLock]. */
    private val pendingMetadataChanges = mutableListOf<MetadataChange>()

    private val heldComponentMetadata = mutableStateMapOf<String, A2uiMetadata>()

    private val metadataListeners = AtomicReference<List<MetadataListener>>(emptyList())

    /** 1 while one thread delivers [pendingMetadataChanges]; see [flushMetadataChanges]. */
    private val metadataDelivery = AtomicInt(0)

    /** Whether this surface published within the last window (see [applyThrottled]). */
    private var repaintWindowOpen = false

    /** Whether the fail-open of a dead host scope was reported; guarded by [stageLock]. */
    private var failOpenReported = false

    /** Whether [stageLock] is held. For tests of the lock-free callouts only. */
    internal val stageLockHeld: Boolean
        get() = stageLock.load() != 0

    private inline fun <T> withStageLock(block: () -> T): T {
        while (!stageLock.compareAndSet(0, 1)) {
            // Spin: another thread is staging or publishing.
        }
        try {
            return block()
        } finally {
            stageLock.store(0)
        }
    }

    /**
     * The components as the next message must see them: the published ones with the staged ones
     * over them: the published map itself when nothing is staged, else a copy taken under
     * [stageLock]. [Invariant] A publication does not change this content, so reads across one
     * message agree.
     */
    internal val heldComponents: Map<String, ComponentNode>
        get() = withStageLock {
            if (stagedNodes.isEmpty()) components else components.toMap() + stagedNodes
        }

    /** The host's index of [heldComponents]; every [apply] drops it, the host sets it again. */
    internal var heldGraph: HeldComponentGraph? = null

    /** The root id as the next message must see it: the staged one, else the published one. */
    internal val heldRootComponentId: String?
        get() = withStageLock { stagedRootId ?: rootComponentId }

    /** Whether the renderer should attach the full data model in action metadata per A2UI v1.0. */
    public var sendDataModel: Boolean by mutableStateOf(false)
        private set

    /** The design theme applied to this surface, combining host and agent themes. */
    public var theme: ThemeSpec? by mutableStateOf(null)
        private set

    /** Live display mode override (light/dark/system) set dynamically via catalog functions. */
    public var modeOverride: ThemeMode? by mutableStateOf(null)
        private set

    /**
     * Validated non-theme surface extensions from `createSurface.metadata.extensions` (RFC-0013
     * §4.2).
     *
     * [Invariant] Excludes [CreateSurface.ANYSDUI_THEME] (which is decoded into [theme]). Bounded
     * by [MAX_SURFACE_EXTENSIONS] entries and [MAX_SURFACE_EXTENSION_CHARS] UTF-16 characters per
     * entry. Cleared to [emptyMap] on every `createSurface` and `deleteSurface`. [metadata] holds
     * these and the non-object entries too, and is the one local writes change.
     */
    public var extensions: Map<String, JsonObject> by mutableStateOf(emptyMap())
        private set

    /**
     * The surface's `metadata`, or null when it has no extensions; see [extensions] for the
     * object-valued subset.
     *
     * [Invariant] Holds every received non-theme entry that passed the ingress checks, non-object
     * values included, plus the applied agent theme under [CreateSurface.ANYSDUI_THEME]. Replaced
     * by every `createSurface`, cleared by `deleteSurface`, and changed by [setMetadata],
     * [setExtension] and [removeExtension], which do not change [extensions] or [theme].
     * [Invariant] A value with no extensions is stored as null.
     */
    public val metadata: A2uiMetadata?
        get() = metadataState

    private var metadataState by mutableStateOf<A2uiMetadata?>(null)

    /**
     * Replaces the surface's [metadata] with a copy of [metadata]; an equal value changes nothing
     * and notifies no one.
     *
     * [Invariant] Judged as a wire `createSurface` is: at most [MAX_SURFACE_EXTENSIONS] entries not
     * counting [CreateSurface.ANYSDUI_THEME], each key a UAX #31 identifier not starting with `@`,
     * each entry at most [MAX_SURFACE_EXTENSION_CHARS] characters (the theme at most the host's
     * theme limit) and nested at most [MAX_JSON_DEPTH] levels. Callable from any thread; the
     * listeners run as [onMetadataChanged] states.
     *
     * @throws IllegalArgumentException with the first fault, leaving the value unchanged.
     */
    public fun setMetadata(metadata: A2uiMetadata?) {
        val checked = requireValidMetadata(metadata, maxThemeChars, surfaceId)
        withStageLock {
            if (metadataState != checked) {
                metadataState = checked
                pendingMetadataChanges.add(MetadataChange(null, checked))
            }
        }
        flushMetadataChanges()
    }

    /**
     * Sets the surface's extension [key] to a copy of [value]; a JSON null is a value. Judged as
     * [setMetadata] judges it.
     */
    public fun setExtension(key: String, value: JsonElement) {
        changeSurfaceExtensions { it + (key to value) }
    }

    /** Removes the surface's extension [key]; the last one leaves [metadata] null. */
    public fun removeExtension(key: String) {
        changeSurfaceExtensions { it - key }
    }

    private fun changeSurfaceExtensions(
        change: (Map<String, JsonElement>) -> Map<String, JsonElement>
    ) {
        withStageLock {
            val next =
                requireValidMetadata(
                    A2uiMetadata(JsonObject(change(metadataState?.extensions.orEmpty()))),
                    maxThemeChars,
                    surfaceId,
                )
            if (metadataState != next) {
                metadataState = next
                pendingMetadataChanges.add(MetadataChange(null, next))
            }
        }
        flushMetadataChanges()
    }

    /**
     * The `metadata` of component [componentId], or null when it has none. Observable: a reader
     * recomposes when it changes, and a change to any component's metadata re-runs every reader.
     *
     * [Invariant] Published with [components] and trailing it on a throttled host.
     */
    public fun componentMetadata(componentId: String): A2uiMetadata? =
        heldComponentMetadata[componentId]

    /**
     * Replaces the metadata of component [componentId] with a copy of [metadata], judged as
     * [setMetadata] judges it except that no entry is exempt from the count. An equal value changes
     * nothing; a different one is written at once, also over an update a throttled host has staged.
     *
     * @throws IllegalArgumentException for a component the surface does not hold, or the first
     *   fault of [metadata].
     */
    public fun setComponentMetadata(componentId: String, metadata: A2uiMetadata?) {
        changeComponentMetadata(componentId) { metadata }
    }

    /** Sets extension [key] of component [componentId]; judged as [setComponentMetadata]. */
    public fun setComponentExtension(componentId: String, key: String, value: JsonElement) {
        changeComponentMetadata(componentId) {
            A2uiMetadata(JsonObject(it.orEmpty() + (key to value)))
        }
    }

    /** Removes extension [key] of component [componentId]; the last one leaves it with none. */
    public fun removeComponentExtension(componentId: String, key: String) {
        changeComponentMetadata(componentId) { A2uiMetadata(JsonObject(it.orEmpty() - key)) }
    }

    private fun changeComponentMetadata(
        componentId: String,
        change: (Map<String, JsonElement>?) -> A2uiMetadata?,
    ) {
        withStageLock {
            require(components.containsKey(componentId) || stagedNodes.containsKey(componentId)) {
                "surface '${echoedId(surfaceId)}' holds no component '${echoedId(componentId)}'"
            }
            val next =
                requireValidMetadata(
                    change(heldComponentMetadata[componentId]?.extensions),
                    null,
                    surfaceId,
                )
            stagedMetadata.remove(componentId)
            writeComponentMetadata(componentId, next)
        }
        flushMetadataChanges()
    }

    /** Writes [next] for [componentId] and queues the change when it differs; holds [stageLock]. */
    private fun writeComponentMetadata(componentId: String, next: A2uiMetadata?): Boolean {
        if (heldComponentMetadata[componentId] == next) return false
        if (next == null) heldComponentMetadata.remove(componentId)
        else heldComponentMetadata[componentId] = next
        pendingMetadataChanges.add(MetadataChange(componentId, next))
        return true
    }

    /**
     * Replaces all metadata with [surface] and [byComponent] and queues a change for each holder
     * whose value differs; holds [stageLock].
     */
    private fun replaceMetadata(surface: A2uiMetadata?, byComponent: Map<String, A2uiMetadata>) {
        stagedMetadata.clear()
        if (metadataState != surface) {
            metadataState = surface
            pendingMetadataChanges.add(MetadataChange(null, surface))
        }
        for (id in heldComponentMetadata.keys.toList()) {
            if (id !in byComponent) writeComponentMetadata(id, null)
        }
        for ((id, md) in byComponent) writeComponentMetadata(id, md)
    }

    /**
     * Delivers the changes written so far to the [onMetadataChanged] listeners, in write order.
     *
     * [Invariant] The queue is taken under [stageLock] and delivered after it is released. One
     * thread delivers at a time: a call made from a listener, or while another thread delivers,
     * returns at once and its change is delivered by the delivering thread after the current one. A
     * listener that throws is reported once and the rest still run.
     */
    private fun flushMetadataChanges() {
        while (true) {
            if (!metadataDelivery.compareAndSet(0, 1)) return
            try {
                while (true) {
                    val batch = withStageLock {
                        if (pendingMetadataChanges.isEmpty()) {
                            emptyList()
                        } else {
                            pendingMetadataChanges.toList().also { pendingMetadataChanges.clear() }
                        }
                    }
                    if (batch.isEmpty()) break
                    for (change in batch) {
                        for (listener in metadataListeners.load()) {
                            if (listener.closed.load() != 0) continue
                            try {
                                listener.callback(change.componentId, change.metadata)
                            } catch (e: Throwable) {
                                // Also a CancellationException: the batch is already dequeued,
                                // and a rethrow could skip the message being applied.
                                SduiDiagnostics.report(
                                    "AnySDUI: surface '${echoedId(surfaceId)}': a metadata listener threw ${e::class.simpleName ?: "a throwable"}; the others still run"
                                )
                            }
                        }
                    }
                }
            } finally {
                metadataDelivery.store(0)
            }
            if (!withStageLock { pendingMetadataChanges.isNotEmpty() }) return
        }
    }

    internal fun addMetadataListener(
        callback: (componentId: String?, metadata: A2uiMetadata?) -> Unit
    ): AutoCloseable {
        val listener = MetadataListener(callback)
        while (true) {
            val current = metadataListeners.load()
            if (metadataListeners.compareAndSet(current, current + listener)) break
        }
        return AutoCloseable {
            listener.closed.store(1)
            while (true) {
                val current = metadataListeners.load()
                if (metadataListeners.compareAndSet(current, current - listener)) break
            }
        }
    }

    /**
     * The mode every renderer path uses: [modeOverride], then the theme's own mode, then
     * [ThemeMode.SYSTEM].
     */
    internal val effectiveThemeMode: ThemeMode
        get() = modeOverride ?: theme?.mode ?: ThemeMode.SYSTEM

    internal val interactionSources = mutableMapOf<String, MutableInteractionSource>()

    /**
     * The placements of this surface that run a state-transition animation, at most
     * [MAX_STATE_ANIMATIONS] (RFC-0006 MD-7).
     *
     * [Invariant] A placement counts once however many of its clocks run (its modifier chain and
     * each animated parameter); one id placed twice counts twice. Used in composition and in
     * effects on the composing thread.
     */
    internal val stateMotionSlots = MotionSlots(MAX_STATE_ANIMATIONS)

    /**
     * The children of this surface that enter or leave, at most [MAX_CHILD_MOTIONS]; the pool is
     * the display entry's, never the id's (RFC-0006 MD-7).
     */
    internal val childMotionSlots = MotionSlots(MAX_CHILD_MOTIONS)

    /**
     * The mesh gradient brushes of this surface, each of which rasterises one 256 by 256 bitmap
     * (256 KiB), at most [MAX_MESH_BRUSHES]; a unit is one resolver call site, so one id placed
     * twice counts twice. The bound is per surface, not per process.
     *
     * [Invariant] Shared by every call site of this state on one composing thread, as
     * [stateMotionSlots] is: one state shown twice shares the limit, which only tightens the bound.
     */
    internal val meshBrushBudget = RenderBudget(MAX_MESH_BRUSHES)

    private var ownRegexBudget = RegexStepBudget()

    /**
     * The token bucket of regex matching steps this surface draws on; see [RegexStepBudget]. The
     * bucket of its [host], shared by all the host's surfaces; a state without a host has one of
     * its own. A test replaces the own bucket to use a clock it controls.
     */
    internal var regexBudget: RegexStepBudget
        get() = host?.regexBudget ?: ownRegexBudget
        set(value) {
            ownRegexBudget = value
        }

    /** How many placements run a state-transition animation now; see [stateMotionSlots]. */
    internal val runningStateAnimations: Int
        get() = stateMotionSlots.running

    /** The running clocks of each animating placement, keyed by the placement's identity. */
    internal val nodeClocks: Map<Any, Int>
        get() = stateMotionSlots.clocks

    /**
     * Counts the `createSurface` messages this state has applied. A child list remembers its enter
     * and exit bookkeeping under it, so the first pass after a create enters nothing and drops
     * every leaving copy (RFC-0006 §6.5 First render, Lifecycle).
     */
    internal var lifecycleEpoch: Int by mutableIntStateOf(0)

    /**
     * How many placements of each static child id are composed live now (not inside a leaving
     * copy); a leaving child whose id is referenced elsewhere is removed at once (RFC-0006 §6.5
     * Lifecycle). Written and read on the composing thread only.
     */
    internal val liveRefs = mutableMapOf<String, Int>()

    /**
     * The leaving copies of each static child id, so a live placement of the id can drop them. At
     * most [MAX_CHILD_MOTIONS] copies exist, through [childMotionSlots]. Composing thread only.
     */
    internal val leavingById = mutableMapOf<String, MutableSet<LeavingCopy>>()

    /**
     * The data root as of the last applied frame, which a leaving copy reads instead of the live
     * root (RFC-0006 §6.5 Where the leaving child comes from). Written by [SduiSurface] in a side
     * effect, only under a theme that declares an enter or exit.
     */
    internal var shownDataRoot: JsonElement = JsonObject(emptyMap())

    /**
     * Retrieves or allocates the [MutableInteractionSource] for [nodeId] scoped to this surface
     * instance.
     *
     * [Invariant] Preserves memoization across derived [RenderScope] instances.
     */
    public fun interactionSourceFor(nodeId: String): MutableInteractionSource =
        interactionSources.getOrPut(nodeId) { MutableInteractionSource() }

    /**
     * Applies an incoming A2uiMessage to update the surface state.
     *
     * [Invariant] A `createSurface` agent theme (`metadata.extensions.anysdui_theme`) is applied
     * only when it is at most [maxThemeChars] characters, an object, and passes
     * [validateThemeSpec], the checks [SurfaceHost.apply] runs. A state without a host runs every
     * one of these checks except the catalog's `ThemeSpec` schema check, which only
     * [SurfaceHost.apply] adds. A theme that fails is dropped with one diagnostic (the surface, the
     * number of failed checks and the first one's path, which can end in a token name; no theme
     * value) and the surface is created without it; no `error` is sent from here, as for a data
     * write a state without a host refuses. Non-theme entries in `metadata.extensions` are filtered
     * by [filterRetainedExtensions] ([MAX_SURFACE_EXTENSIONS], [MAX_SURFACE_EXTENSION_CHARS],
     * [MAX_JSON_DEPTH], and [validateXrPanelSpec] for [CreateSurface.ANYSDUI_XR_PANEL]) and stored
     * in [metadata] (every passing entry, with the applied theme) and in [extensions] (the objects
     * among them), with one diagnostic when `host == null` and any entry is dropped (RFC-0013
     * §4.2). [Anti-Pattern] [updateTheme] and [decodeThemeSpec] are the host application's own path
     * and check nothing: do not pass an agent's JSON through them. [Invariant] A `createSurface`
     * data model that nests deeper than [DataModel.MAX_TREE_DEPTH] levels is not installed: the
     * surface is created with an empty data model and the drop is reported once, to the host's
     * agent as `VALIDATION_FAILED` at `/dataModel`, else as a diagnostic. [Invariant] Runs none of
     * [SurfaceHost.apply]'s other ingress integrity rules: no component depth limit, no
     * duplicate-id, id-syntax, pointer-syntax or graph check. [Invariant] An `updateComponents`
     * component whose JSON, apart from its `metadata`, equals the one held under its id keeps the
     * held [ComponentNode] object, and nothing that reads it recomposes; any difference stores a
     * new object. `createSurface` replaces every node. [Invariant] A component's `metadata` is kept
     * out of its node's props and stored under its id ([componentMetadata]); an update that changes
     * only metadata keeps the node, and one that omits it clears it. [Invariant] Publishes what
     * [applyThrottled] staged first, so the message lands over it and is shown at once.
     */
    public fun apply(message: A2uiMessage) {
        try {
            heldGraph = null
            publishStaged()
            applyNow(message)
        } finally {
            flushMetadataChanges()
        }
    }

    /**
     * Resets the data model to [created], the `createSurface` content, unless it nests deeper than
     * [DataModel.MAX_TREE_DEPTH] levels: then to `{}`, and the drop is reported. Checked here,
     * where the tree is installed, because whatever walks it later recurses once per level.
     */
    private fun installDataModel(created: JsonObject) {
        if (!DataModel.nestsDeeperThan(created, DataModel.MAX_TREE_DEPTH)) {
            dataModel.reset(created)
            return
        }
        dataModel.reset(JsonObject(emptyMap()))
        val reason =
            "the data model nests deeper than ${DataModel.MAX_TREE_DEPTH} levels; the surface is " +
                "created with an empty data model"
        host?.reportDroppedDataModel(surfaceId, reason)
            ?: SduiDiagnostics.report("AnySDUI: surface '${echoedId(surfaceId)}': $reason")
    }

    private fun applyNow(message: A2uiMessage) {
        when (message) {
            is CreateSurface -> {
                if (message.surfaceId != surfaceId) return
                lifecycleEpoch++
                catalogId = message.catalogId
                componentNodes.clear()
                interactionSources.clear()
                agentCallValues.clear()
                pendingUrlHandOff = null
                sendDataModel = message.sendDataModel
                extensions = emptyMap()
                // The same checks whoever calls: a host has already run them and stripped a failing
                // theme.
                val themeCheck = agentThemeCheck(message, maxThemeChars)
                if (themeCheck.errors.isNotEmpty()) {
                    val what =
                        if (themeCheck.motionDropped) "the agent theme's motion"
                        else "the agent theme"
                    SduiDiagnostics.report(
                        "AnySDUI: surface '${echoedId(surfaceId)}': $what is dropped, it fails " +
                            "${themeCheck.errors.size} check(s), the first at '${echoedId(themeCheck.errors.first().path)}'"
                    )
                }
                val agentTheme = themeCheck.theme?.let { decodeThemeSpec(it).getOrNull() }
                theme = resolveThemeForPolicy(agentTheme, host?.hostTheme, themePolicy())
                modeOverride = null
                val retainedExtensions =
                    filterRetainedExtensions(
                        message.metadata?.extensions,
                        message.surfaceId,
                    )
                if (retainedExtensions.errors.isNotEmpty() && host == null) {
                    SduiDiagnostics.report(
                        "AnySDUI: [VALIDATION_FAILED] createSurface extension for surface " +
                            "'${echoedId(message.surfaceId)}' rejected: " +
                            diagnosticText(retainedExtensions.errors.first().message)
                    )
                }
                extensions = retainedExtensions.kept
                val surfaceMetadata =
                    (retainedExtensions.entries +
                            listOfNotNull(
                                themeCheck.theme?.let { CreateSurface.ANYSDUI_THEME to it }
                            ))
                        .let { if (it.isEmpty()) null else A2uiMetadata(JsonObject(it)) }
                val componentMetadata = mutableMapOf<String, A2uiMetadata>()
                installDataModel(message.dataModel ?: JsonObject(emptyMap()))
                message.components?.forEach { componentJson ->
                    val node = parseComponentNode(componentJson)
                    componentNodes[node.id] = node
                    parseComponentMetadata(componentJson)?.let { componentMetadata[node.id] = it }
                }
                withStageLock { replaceMetadata(surfaceMetadata, componentMetadata) }
                val hasExplicitRoot =
                    message.components?.any { componentIdOf(it) == "root" } == true
                rootComponentId =
                    when {
                        hasExplicitRoot -> "root"
                        allowFallbackToFirstComponentAsRoot ->
                            message.components?.firstOrNull()?.let {
                                componentIdOf(it)
                            }
                        else -> null
                    }
            }
            is UpdateComponents -> {
                if (message.surfaceId != surfaceId) return
                withStageLock { applyComponents(message) }
            }
            is UpdateDataModel -> {
                if (message.surfaceId != surfaceId) return
                // The agent chose the path: a refused write is reported, never thrown into the
                // transport loop.
                val refused =
                    dataModel.trySet(message.path, message.value, host?.limits?.maxDataModelBytes)
                        ?: return
                host?.reportRejectedDataWrite(surfaceId, refused)
                    ?: SduiDiagnostics.report("AnySDUI: $refused")
            }
            is DeleteSurface -> {
                if (message.surfaceId != surfaceId) return
                componentNodes.clear()
                interactionSources.clear()
                agentCallValues.clear()
                pendingUrlHandOff = null
                dataModel.reset(JsonObject(emptyMap()))
                rootComponentId = null
                sendDataModel = false
                theme = null
                modeOverride = null
                extensions = emptyMap()
                withStageLock { replaceMetadata(null, emptyMap()) }
            }
            else -> {
                // Function calls and responses are routed by SurfaceHost; renderer → agent messages
                // never arrive here
            }
        }
    }

    /** Applies [message]'s components; the caller holds [stageLock]. */
    private fun applyComponents(message: UpdateComponents) {
        message.components.forEach { componentJson ->
            val node = parseComponentNode(componentJson)
            // A component sent again unchanged keeps its node object: it is compared here, once per
            // message, so a placement can tell a changed node by identity and never walks its
            // properties.
            val held = components[node.id]
            if (held?.props != node.props) componentNodes[node.id] = node
            writeComponentMetadata(node.id, parseComponentMetadata(componentJson))
        }
        rootAfter(message, rootComponentId)?.let { rootComponentId = it }
    }

    /** The root id [message] sets when the surface's root is [current], or null for no change. */
    private fun rootAfter(message: UpdateComponents, current: String?): String? {
        if (message.components.any { componentIdOf(it) == "root" }) {
            return "root"
        }
        if (current == null && allowFallbackToFirstComponentAsRoot) {
            return message.components.firstOrNull()?.let { componentIdOf(it) }
        }
        return null
    }

    /** What [applyThrottled] did: whether it opened a window, and a data write it refused. */
    internal class ThrottledApply(val windowOpened: Boolean, val refusal: String?)

    /**
     * [apply] for a host with [SurfaceHostLimits.maxRepaintsPerSecond], for `updateComponents` and
     * `updateDataModel`; any other message is applied as [apply] does. With no window open the
     * message is applied at once and a window opens (the leading edge); with one open the change is
     * staged, judged against the staged tree, and [endRepaintWindow] publishes it (the trailing
     * edge).
     *
     * [Invariant] Nothing is reported from here: a refused data write comes back as
     * [ThrottledApply.refusal], for the caller to report once the lock is released. A
     * `windowOpened` result obliges the caller to arrange an [endRepaintWindow].
     */
    internal fun applyThrottled(message: A2uiMessage): ThrottledApply =
        try {
            applyThrottledNow(message.also { heldGraph = null })
        } finally {
            flushMetadataChanges()
        }

    private fun applyThrottledNow(message: A2uiMessage): ThrottledApply {
        when (message) {
            is UpdateComponents -> {
                if (message.surfaceId != surfaceId) return NO_WINDOW
                return withStageLock {
                    if (repaintWindowOpen) {
                        stageComponents(message)
                        NO_WINDOW
                    } else {
                        applyComponents(message)
                        repaintWindowOpen = true
                        ThrottledApply(windowOpened = true, refusal = null)
                    }
                }
            }
            is UpdateDataModel -> {
                if (message.surfaceId != surfaceId) return NO_WINDOW
                val maxBytes = host?.limits?.maxDataModelBytes
                return withStageLock {
                    if (repaintWindowOpen) {
                        ThrottledApply(
                            windowOpened = false,
                            refusal =
                                dataModel.trySet(
                                    message.path,
                                    message.value,
                                    maxBytes,
                                    stage = true,
                                ),
                        )
                    } else {
                        val refusal = dataModel.trySet(message.path, message.value, maxBytes)
                        repaintWindowOpen = true
                        ThrottledApply(windowOpened = true, refusal = refusal)
                    }
                }
            }
            else -> {
                apply(message)
                return NO_WINDOW
            }
        }
    }

    /** Stages [message]'s components over the held ones; the caller holds [stageLock]. */
    private fun stageComponents(message: UpdateComponents) {
        message.components.forEach { componentJson ->
            val node = parseComponentNode(componentJson)
            val held = stagedNodes[node.id] ?: components[node.id]
            if (held?.props != node.props) stagedNodes[node.id] = node
            val metadata = parseComponentMetadata(componentJson)
            val heldMetadata =
                if (node.id in stagedMetadata) stagedMetadata[node.id]
                else heldComponentMetadata[node.id]
            if (heldMetadata != metadata) stagedMetadata[node.id] = metadata
        }
        rootAfter(message, stagedRootId ?: rootComponentId)?.let { stagedRootId = it }
    }

    /**
     * Opens a window if none is open and returns whether it did; the caller then arranges the
     * [endRepaintWindow]. A new surface opens one, so its first update waits for it.
     */
    internal fun openRepaintWindow(): Boolean = withStageLock {
        if (repaintWindowOpen) {
            false
        } else {
            repaintWindowOpen = true
            true
        }
    }

    /**
     * Publishes what is staged and returns whether the window stays open for another round: only
     * when something was published and the host's scope is still [scopeActive]. Otherwise the next
     * message is a leading edge again.
     *
     * [Invariant] The first time it runs with a dead scope it reports one diagnostic, after the
     * lock is released: the throttle is off from then on, and that must not be silent.
     */
    internal fun endRepaintWindow(scopeActive: Boolean): Boolean {
        var reportFailOpen = false
        val open = withStageLock {
            var published = false
            try {
                published = publishStagedLocked()
            } finally {
                repaintWindowOpen = published && scopeActive
            }
            if (!scopeActive && !failOpenReported) {
                failOpenReported = true
                reportFailOpen = true
            }
            repaintWindowOpen
        }
        flushMetadataChanges()
        if (reportFailOpen) {
            SduiDiagnostics.report(
                "AnySDUI: surface '${echoedId(surfaceId)}': the host's coroutine scope is " +
                    "cancelled, so repaints are no longer throttled and updates are published at once"
            )
        }
        return open
    }

    /**
     * Publishes the staged components, root and data model; returns whether any of them changed.
     */
    internal fun publishStaged(): Boolean {
        val changed = withStageLock { publishStagedLocked() }
        flushMetadataChanges()
        return changed
    }

    /**
     * Publishes only the staged data-model writes, so a read sees every write applied so far;
     * returns whether any were published. Staged components and root stay staged for the repaint
     * tick.
     */
    internal fun publishStagedDataModel(): Boolean = withStageLock { dataModel.publishStaged() }

    private fun publishStagedLocked(): Boolean {
        var changed = false
        // Taken and cleared before any write, so a write that throws leaves nothing staged.
        val nodes = stagedNodes.values.toList()
        stagedNodes.clear()
        val root = stagedRootId
        stagedRootId = null
        // A node whose props equal the published node's is not written, so a change reverted
        // within one window writes nothing (and keeps the held node object).
        for (node in nodes) {
            if (components[node.id]?.props != node.props) {
                componentNodes[node.id] = node
                changed = true
            }
        }
        val metadata = stagedMetadata.entries.toList()
        stagedMetadata.clear()
        for ((id, value) in metadata) {
            if (writeComponentMetadata(id, value)) changed = true
        }
        root?.let {
            if (rootComponentId != it) {
                rootComponentId = it
                changed = true
            }
        }
        if (dataModel.publishStaged()) changed = true
        return changed
    }

    /**
     * Replaces the active theme on behalf of the host application.
     *
     * [Invariant] Not subject to [SurfaceHost.themePolicy]: this is the host's own path (for
     * example the Playground editor). Agent theme changes go through `setTheme`, which applies the
     * policy. [Anti-Pattern] Calling it from an agent-callable function registered with
     * [FunctionRegistry.register] without checking [SurfaceHost.themePolicy] there: the agent would
     * change the theme past the policy.
     */
    public fun updateTheme(newTheme: ThemeSpec) {
        theme = newTheme
    }

    /**
     * Overrides the theme mode (light, dark, or system) on behalf of the host application.
     *
     * [Invariant] Not subject to [SurfaceHost.themePolicy]; agent mode changes go through
     * `setThemeMode`. [Anti-Pattern] Calling it from an agent-callable function registered with
     * [FunctionRegistry.register] without checking [SurfaceHost.themePolicy] there.
     */
    public fun updateMode(newMode: ThemeMode) {
        modeOverride = newMode
    }

    /**
     * Applies an agent's `setTheme` theme under [policy] and returns whether it was applied.
     *
     * [Invariant] [policy] and [hostTheme] are those of the [SurfaceHost] that dispatched the call,
     * never read from this state's own [host]. [Invariant] `HOST_ONLY` changes nothing and returns
     * false. `MERGE` merges [agentTheme] over [hostTheme], not over the current [theme], so a
     * previous agent theme or an [updateTheme] value is discarded; `AGENT_WINS` replaces it.
     */
    internal fun applyAgentTheme(
        agentTheme: ThemeSpec,
        policy: ThemePolicy,
        hostTheme: ThemeSpec?,
    ): Boolean {
        if (policy == ThemePolicy.HOST_ONLY) return false
        theme = resolveThemeForPolicy(agentTheme, hostTheme, policy)
        return true
    }

    /**
     * Applies an agent's `setThemeMode` under [policy], the dispatching host's as for
     * [applyAgentTheme], and returns whether it was applied.
     *
     * [Invariant] `HOST_ONLY` leaves [modeOverride] unchanged and returns false; `MERGE` and
     * `AGENT_WINS` set it.
     */
    internal fun applyAgentMode(mode: ThemeMode, policy: ThemePolicy): Boolean {
        if (policy == ThemePolicy.HOST_ONLY) return false
        modeOverride = mode
        return true
    }

    private fun themePolicy(): ThemePolicy = host?.themePolicy ?: ThemePolicy.MERGE

    /**
     * Resolves a value at the given JSON Pointer path (RFC 6901) from the data model.
     *
     * [Invariant] Safe from any thread; a read in composition depends on every write. Render-path
     * reads use the internal `observePointer`.
     */
    public fun resolvePointer(path: String): JsonElement? {
        return dataModel[path]
    }

    /**
     * The render-path read: resolves [path] through [DataModel.read], so the reading scope
     * recomposes only when a write may have changed that path (see `DataModel.read`).
     *
     * [Invariant] Must run in composition or in a UI event handler on the composing thread.
     */
    internal fun observePointer(path: String): JsonElement? {
        if (refusesReadPath(path)) return null
        return boundedString(dataModel.read(path))
    }

    /**
     * Whether a render-path read refuses [path]: more than [MAX_READ_PATH_CHARS] characters or more
     * than [DataModel.MAX_TREE_DEPTH] `/`. Nothing is stored that deep, and a tracked path costs
     * memory for each of its ancestors. Reports one diagnostic for a refused path.
     */
    internal fun refusesReadPath(path: String): Boolean {
        if (
            path.length <= MAX_READ_PATH_CHARS &&
                path.count { it == '/' } <= DataModel.MAX_TREE_DEPTH
        )
            return false
        SduiDiagnostics.reportOnce(
            "AnySDUI: surface '${echoedId(surfaceId)}': a bound path of more than $MAX_READ_PATH_CHARS characters or " +
                "${DataModel.MAX_TREE_DEPTH} segments reads as no value"
        )
        return true
    }

    /**
     * Returns [value], or null for a string of more than [MAX_RESOLVED_STRING_CHARS] characters,
     * with one diagnostic: the bound on each string a placement reads, not on their sum.
     */
    internal fun boundedString(value: JsonElement?): JsonElement? =
        if (value is JsonPrimitive && value.isString && refusesText(value.content)) null else value

    /**
     * Whether [text] is over [MAX_RESOLVED_STRING_CHARS] characters; reports one diagnostic when it
     * is.
     */
    internal fun refusesText(text: String): Boolean {
        if (text.length <= MAX_RESOLVED_STRING_CHARS) return false
        SduiDiagnostics.reportOnce(
            "AnySDUI: surface '${echoedId(surfaceId)}': a string of more than $MAX_RESOLVED_STRING_CHARS characters " +
                "reads as no value"
        )
        return true
    }

    private fun parseComponentNode(json: JsonObject): ComponentNode {
        val id =
            componentIdOf(json) ?: throw IllegalArgumentException("Component JSON is missing 'id'")
        val component =
            (json["component"] as? JsonPrimitive)?.content
                ?: throw IllegalArgumentException("Component JSON is missing 'component' name")
        // `@metadata` is the envelope, kept out of the props a placement compares.
        return ComponentNode(
            id,
            component,
            if ("@metadata" in json) JsonObject(json - "@metadata") else json,
        )
    }

    private fun parseComponentMetadata(json: JsonObject): A2uiMetadata? {
        val extensions = (json["@metadata"] as? JsonObject)?.get("extensions") as? JsonObject
        return if (extensions.isNullOrEmpty()) null else A2uiMetadata(extensions)
    }
}

/** A metadata change waiting for delivery: [componentId] null is the surface. */
private class MetadataChange(val componentId: String?, val metadata: A2uiMetadata?)

private class MetadataListener(
    val callback: (componentId: String?, metadata: A2uiMetadata?) -> Unit
) {
    val closed = AtomicInt(0)
}

/**
 * Calls [listener] with the component id (null for the surface) and the new metadata after each
 * change of a surface's or a component's metadata; returns the handle that stops the calls.
 *
 * [Invariant] A change is delivered once, in write order, after the state's lock is released, so a
 * listener may call the setters and close its own handle; what it sets is delivered after the
 * current call. A listener runs on whichever thread is delivering, which may not be the thread that
 * made the change, and that thread keeps delivering while changes are pending. A listener that
 * throws, `CancellationException` included, is reported by class name and the rest still run. An
 * equal write delivers nothing. A metadata-only `updateComponents` delivers one call for the
 * component and does not replace its [ComponentNode]. [Anti-Pattern] Blocking in a listener: it
 * delays the delivery of every other writer's changes.
 */
public fun SurfaceState.onMetadataChanged(
    listener: (componentId: String?, metadata: A2uiMetadata?) -> Unit
): AutoCloseable = addMetadataListener(listener)

/**
 * A leaving child's copy, as the surface tracks it by id. [dropped] is set when a live placement of
 * the same id appears: the copy then draws nothing and is removed on its list's next pass.
 */
internal class LeavingCopy {
    val dropped = mutableStateOf(false)
}

private val NO_WINDOW = SurfaceState.ThrottledApply(windowOpened = false, refusal = null)

/**
 * Resolves the theme a surface shows for an agent-supplied [agentTheme] under [policy]: `HOST_ONLY`
 * gives [hostTheme], `AGENT_WINS` gives the agent theme (or [hostTheme] when there is none), and
 * `MERGE` gives `hostTheme.mergeWith(agentTheme)` when both exist, otherwise whichever exists.
 */
internal fun resolveThemeForPolicy(
    agentTheme: ThemeSpec?,
    hostTheme: ThemeSpec?,
    policy: ThemePolicy,
): ThemeSpec? =
    when (policy) {
        ThemePolicy.HOST_ONLY -> hostTheme
        ThemePolicy.AGENT_WINS -> agentTheme ?: hostTheme
        ThemePolicy.MERGE ->
            if (hostTheme != null && agentTheme != null) hostTheme.mergeWith(agentTheme)
            else agentTheme ?: hostTheme
    }

/**
 * The most characters of a string a component reads through its scope; the limit of a
 * `formatString` output too.
 */
internal const val MAX_RESOLVED_STRING_CHARS = ExpressionEvaluator.MAX_OUTPUT_CHARS

/** The most characters of a data-model path a component reads through its scope. */
internal const val MAX_READ_PATH_CHARS = 1_024

/**
 * The most nodes of one surface that run a state-transition animation at once; a change past it
 * snaps (RFC-0006 MD-7).
 */
internal const val MAX_STATE_ANIMATIONS = 256

/**
 * The most children of one surface that enter or leave at once; the rest snap or vanish (RFC-0006
 * MD-7).
 */
internal const val MAX_CHILD_MOTIONS = 32

/**
 * The most mesh gradient brushes of one surface at once; a brush past it draws a linear gradient of
 * its first and last colors.
 */
internal const val MAX_MESH_BRUSHES = 8

/**
 * The mode this surface resolves colours in, as [SduiSurface] provides it on [LocalThemeMode].
 *
 * [Invariant] [SurfaceState.effectiveThemeMode] when that is light or dark; when it is
 * [ThemeMode.SYSTEM], the [LocalThemeMode] enclosing the call, which is [ThemeMode.SYSTEM] too
 * unless a host provides one.
 */
@Composable
internal fun SurfaceState.composedThemeMode(): ThemeMode = effectiveThemeMode.let {
    if (it == ThemeMode.SYSTEM) LocalThemeMode.current else it
}

internal const val MAX_SURFACE_EXTENSIONS = 16
internal const val MAX_SURFACE_EXTENSION_CHARS = 4_096

/**
 * What [filterRetainedExtensions] kept: [entries] is every non-theme entry that passed, non-object
 * values included; [kept] its object-valued subset.
 */
internal class RetainedExtensions(
    val kept: Map<String, JsonObject>,
    val entries: Map<String, JsonElement>,
    val errors: List<A2uiError.Validation>,
)

/**
 * Filters the non-theme entries of a `createSurface`'s `metadata.extensions` [extensions]: a key
 * that is not a UAX #31 identifier, an entry nested past [MAX_JSON_DEPTH], over [maxExtensionChars]
 * characters, or an invalid [CreateSurface.ANYSDUI_XR_PANEL] is dropped with an error.
 *
 * [Invariant] The cap [maxExtensions] counts every entry that passes, whatever its value, and the
 * entries past it are dropped with one error.
 */
internal fun filterRetainedExtensions(
    extensions: JsonObject?,
    surfaceId: String,
    maxExtensionChars: Int = MAX_SURFACE_EXTENSION_CHARS,
    maxExtensions: Int = MAX_SURFACE_EXTENSIONS,
): RetainedExtensions {
    if (extensions == null || extensions.isEmpty()) {
        return RetainedExtensions(emptyMap(), emptyMap(), emptyList())
    }
    val kept = mutableMapOf<String, JsonObject>()
    val entries = mutableMapOf<String, JsonElement>()
    val errors = mutableListOf<A2uiError.Validation>()
    var capErrorEmitted = false

    for ((key, value) in extensions) {
        if (key == CreateSurface.ANYSDUI_THEME) continue
        val keyPath = "/metadata/extensions/${encodeSegment(echoedId(key)!!)}"
        if (key.startsWith("@") || !isUax31Identifier(key)) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "Invalid metadata.extensions key '${echoedId(key)}': must be a UAX #31 identifier and not start with '@'",
                    surfaceId = surfaceId,
                    path = keyPath,
                )
            )
            continue
        }
        if (exceedsJsonDepth(value)) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "Extension '${echoedId(key)}' for surface '${echoedId(surfaceId)}' is nested deeper than $MAX_JSON_DEPTH levels",
                    surfaceId = surfaceId,
                    path = keyPath,
                )
            )
            continue
        }
        if (value.toString().length > maxExtensionChars) {
            errors.add(
                A2uiError.Validation(
                    message =
                        "Extension '${echoedId(key)}' for surface '${echoedId(surfaceId)}' exceeds the $MAX_SURFACE_EXTENSION_CHARS character limit",
                    surfaceId = surfaceId,
                    path = keyPath,
                )
            )
            continue
        }
        if (key == CreateSurface.ANYSDUI_XR_PANEL) {
            if (value !is JsonObject) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "Extension '${echoedId(key)}' for surface '${echoedId(surfaceId)}' must be a JSON object",
                        surfaceId = surfaceId,
                        path = keyPath,
                    )
                )
                continue
            }
            val xrErrors = validateXrPanelSpec(value, surfaceId, keyPath)
            if (xrErrors.isNotEmpty()) {
                errors.addAll(xrErrors)
                continue
            }
        }
        // A2UI v1.0 common_types.json#/$defs/Extensions allows non-object values under vendor
        // extension keys (e.g. {"vendor_flag": 1}); they count toward the cap and are kept in
        // `entries`, and `kept` holds the objects among them.
        if (entries.size >= maxExtensions) {
            if (!capErrorEmitted) {
                errors.add(
                    A2uiError.Validation(
                        message =
                            "metadata.extensions for surface '${echoedId(surfaceId)}' exceeds the $MAX_SURFACE_EXTENSIONS extension limit",
                        surfaceId = surfaceId,
                        path = "/metadata/extensions",
                    )
                )
                capErrorEmitted = true
            }
            continue
        }
        entries[key] = value
        if (value is JsonObject) kept[key] = value
    }
    return RetainedExtensions(kept, entries, errors)
}

/**
 * The first fault of the `extensions` [extensions], found at [path], or null: more than
 * [MAX_SURFACE_EXTENSIONS] entries, then a key that is not a UAX #31 identifier or starts with `@`,
 * then an entry nested past [MAX_JSON_DEPTH] or over [MAX_SURFACE_EXTENSION_CHARS] characters.
 *
 * [Invariant] With a [maxThemeChars] the entry [CreateSurface.ANYSDUI_THEME] is not counted and is
 * bounded by [maxThemeChars] instead. The checks run in this order so a count fault is reported
 * before any key is walked, and the depth is checked before an entry is measured as text.
 */
internal fun extensionsFault(
    extensions: JsonObject,
    surfaceId: String,
    path: String,
    maxThemeChars: Int?,
): A2uiError.Validation? {
    fun fault(message: String, at: String) =
        A2uiError.Validation(message = message, surfaceId = surfaceId, path = at)
    val counted =
        extensions.keys.count { maxThemeChars == null || it != CreateSurface.ANYSDUI_THEME }
    if (counted > MAX_SURFACE_EXTENSIONS) {
        return fault(
            "metadata.extensions for surface '${echoedId(surfaceId)}' exceeds the $MAX_SURFACE_EXTENSIONS extension limit",
            path,
        )
    }
    val keyErrors = mutableListOf<A2uiError.Validation>()
    validateMetadataExtensionKeys(extensions, surfaceId, path, keyErrors)
    keyErrors.firstOrNull()?.let {
        return it
    }
    for ((key, value) in extensions) {
        val at = "$path/${encodeSegment(echoedId(key)!!)}"
        if (exceedsJsonDepth(value)) {
            return fault(
                "Extension '${echoedId(key)}' for surface '${echoedId(surfaceId)}' is nested deeper than $MAX_JSON_DEPTH levels",
                at,
            )
        }
        val isTheme = maxThemeChars != null && key == CreateSurface.ANYSDUI_THEME
        val limit = if (isTheme) maxThemeChars!! else MAX_SURFACE_EXTENSION_CHARS
        if (value.toString().length > limit) {
            return fault(
                "Extension '${echoedId(key)}' for surface '${echoedId(surfaceId)}' exceeds the $limit character limit",
                at,
            )
        }
    }
    return null
}

/**
 * Returns a deep copy of [metadata] that passed [extensionsFault], or null when it has no
 * extensions; throws [IllegalArgumentException] with the first fault's message otherwise. A null
 * [maxThemeChars] exempts no entry from the count.
 *
 * [Invariant] The caller's map is read once, by the copy (nested at most [MAX_JSON_DEPTH] levels);
 * every check runs on the copy and the copy is what is returned, so a caller that changes its own
 * map meanwhile cannot store an entry that was not checked.
 */
internal fun requireValidMetadata(
    metadata: A2uiMetadata?,
    maxThemeChars: Int?,
    surfaceId: String = "",
): A2uiMetadata? {
    val extensions = metadata?.extensions?.takeIf { it.isNotEmpty() } ?: return null
    val copy = LinkedHashMap<String, JsonElement>()
    var tooDeep = false
    for ((key, value) in extensions) {
        val copied = copyWithin(value, MAX_JSON_DEPTH)
        if (copied == null) tooDeep = true else copy[key] = copied
    }
    // A too-deep entry is reported in the order of the checks, from the caller's map.
    val checked = if (tooDeep) extensions else JsonObject(copy)
    extensionsFault(checked, surfaceId, "/metadata/extensions", maxThemeChars)?.let {
        throw IllegalArgumentException(it.message)
    }
    check(!tooDeep) { "metadata nested deeper than $MAX_JSON_DEPTH levels" }
    return A2uiMetadata(JsonObject(copy))
}

/**
 * A copy of [element] that shares no map or list with it, or null when it nests more than [levels]
 * objects and arrays.
 */
private fun copyWithin(element: JsonElement, levels: Int): JsonElement? =
    when (element) {
        is JsonObject -> {
            if (levels == 0) null
            else {
                val copy = LinkedHashMap<String, JsonElement>()
                for ((key, value) in element) copy[key] =
                    copyWithin(value, levels - 1) ?: return null
                JsonObject(copy)
            }
        }
        is JsonArray -> {
            if (levels == 0) null
            else JsonArray(element.map { copyWithin(it, levels - 1) ?: return null })
        }
        else -> element
    }
