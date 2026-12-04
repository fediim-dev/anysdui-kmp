@file:OptIn(ExperimentalAtomicApi::class, AnysduiInternalApi::class)

package dev.fediim.anysdui.runtime

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import dev.fediim.anysdui.protocol.*
import dev.fediim.anysdui.validation.AgentThemeResult
import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentIntegrity
import dev.fediim.anysdui.validation.EvaluationFailure
import dev.fediim.anysdui.validation.EvaluationFailureKind
import dev.fediim.anysdui.validation.FunctionHost
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.MAX_COMPONENT_NESTING_DEPTH
import dev.fediim.anysdui.validation.MAX_JSON_DEPTH
import dev.fediim.anysdui.validation.Model3dCameraController
import dev.fediim.anysdui.validation.RegexStepBudget
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ThemeCheck
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemePolicy
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.UrlHandOffResult
import dev.fediim.anysdui.validation.ValidationConfig
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.catalog.isUax31Identifier
import dev.fediim.anysdui.validation.checkThemeSpec
import dev.fediim.anysdui.validation.componentIdOf
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.echoedText
import dev.fediim.anysdui.validation.urlHandOffHost
import dev.fediim.anysdui.validation.validation.validateMetadataExtensionKeys
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.decrementAndFetch
import kotlin.concurrent.atomics.fetchAndIncrement
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Manages the lifecycle of active SDUI surfaces for a client session.
 *
 * Owns the surface registry (`surfaceId -> SurfaceState`), performs optional ingress schema
 * validation via [SduiValidator], routes incoming [A2uiMessage]s to target surface instances,
 * rejects duplicate `createSurface` attempts with an [A2uiError], tears down deleted surfaces upon
 * `deleteSurface`, answers `callRendererFunction` and tracks the renderer's own [callAgentFunction]
 * calls until the agent answers. When a [ModelSourcePolicy] is configured it also enforces that
 * policy's per-surface cap on concurrent model viewports, counted across the merged tree rather
 * than one message.
 *
 * [Invariant] A host validates in [ValidationMode.STRICT] with [SurfaceHostLimits.DEFAULT] unless
 * told otherwise; [ValidationMode.LENIENT] and `SurfaceHostLimits()` are explicit opt-ins, unsafe
 * for an untrusted agent. STRICT with no [validator] and no [registrations] runs the integrity
 * rules only (identifier ids, RFC 6901 paths, rootless refusal, duplicate or missing surface,
 * limits) and no catalog or schema check; catalog validation needs [registrations] or [validator].
 * [Invariant] [apply] checks a message's integrity before any surface changes, so a message refused
 * by an integrity rule leaves the surface as it was (see [apply] for the rules and which host runs
 * them). The one exception is a dangling child on a STRICT validating host given [beginTurn]: it is
 * accepted while the turn is open and reported by [endTurn], and the message is not undone. A
 * message applied with a [ValidationConfig] is not an exception: its flags decide, with no turn
 * deferral. [Invariant] Outbound order. The errors and refusals of one message are sent while it is
 * applied, so they leave in the order [apply] applied the messages. A user action, a component's
 * own write-back and the runtime's own [callAgentFunction] calls are sent at once on the UI thread,
 * in the order the UI issued them (a [callAgentFunction] from other code is sent on its caller's
 * thread); they are ordered against incoming messages only when [apply] is also called on the UI
 * thread, as a loop collecting [SduiTransport.incoming] in a `LaunchedEffect` does. A renderer
 * function's answer, and what it writes (a theme), happen on [coroutineScope] and are ordered
 * against neither. [Invariant] Function boundaries (RFC-0004 A.5) come from [functionRegistry] and
 * from the `allowedCallers` of the catalogs [validator] holds, never from anything the agent sent.
 * A function call bound in the UI that the renderer does not implement is sent as
 * `callAgentFunction` unless a held catalog declares it `agentOnly`, or requires a user activation
 * that a binding never has; a name no catalog declares is sent too, which a host that validates has
 * already refused at ingress. [Invariant] A registered function runs from a component action only
 * when compiled code declared the invocation a user gesture, and a function that requires a user
 * activation never runs for the agent. [Invariant] With [SurfaceHostLimits.maxRepaintsPerSecond] a
 * surface publishes what an agent changed to what Compose reads at most that many times a second:
 * [apply] still applies every message at once and the invariants above hold, but
 * [SurfaceState.components], [SurfaceState.dataModel] and what is drawn may trail by up to one
 * window. The tick that publishes runs on [coroutineScope] and applies, sends and reports nothing.
 */
public class SurfaceHost(
    /** Carries user actions to the agent; null makes a surface display-only. */
    public val transport: SduiTransport? = null,
    /** Lets a surface with no component named `root` take its first component as the root. */
    public val allowFallbackToFirstComponentAsRoot: Boolean = false,
    validator: SduiValidator? = null,
    /**
     * How [apply] treats a faulty message. Defaults to [ValidationMode.STRICT]; pass
     * [ValidationMode.LENIENT] only as an explicit opt-in, unsafe for an untrusted agent.
     */
    public val validationMode: ValidationMode = ValidationMode.STRICT,
    /** The functions a binding or action may call; defaults to the built-in set. */
    public val functionRegistry: FunctionRegistry<SurfaceHost> = FunctionRegistry.default(),
    /**
     * Scope for the host's background work, such as the repaint tick; cancel it to stop that work.
     */
    public val coroutineScope: CoroutineScope =
        CoroutineScope(Dispatchers.Default + SupervisorJob()),
    registrations: List<CatalogRegistration<CatalogRenderer>>? = null,
    /** Which 3D model sources a surface may load; the default denies all, null opts out. */
    public val modelSourcePolicy: ModelSourcePolicy? = ModelSourcePolicy(),
    /**
     * Ceiling on the encoded size of an agent theme, in UTF-16 characters, on both paths. A larger
     * `createSurface` theme (`metadata.extensions.anysdui_theme`) is dropped with a
     * `VALIDATION_FAILED` error and the surface still renders (RFC-0004 A.3); a larger `setTheme`
     * theme fails the call with `EXECUTION_ERROR` (the text starts "An error occurred during
     * function execution. ") and changes nothing.
     *
     * [Invariant] Measured in characters, not bytes, matching the server's existing frame check so
     * the two limits are read in the same unit. [Invariant] Defaults to 64 KB. C6 states 256 KB,
     * but that budget is for a whole message carrying up to 200 components; a realistic theme is
     * single-digit KB, so this keeps roughly tenfold headroom while still refusing an abusive blob
     * that would otherwise be retained for the surface's lifetime.
     */
    override val maxThemeChars: Int = DEFAULT_MAX_THEME_CHARS,
    /** Base design theme configured on the host. */
    public val hostTheme: ThemeSpec? = null,
    /**
     * Policy for agent themes (`createSurface`, `setTheme`, `setThemeMode`) against [hostTheme].
     * Defaults to [ThemePolicy.MERGE].
     */
    override val themePolicy: ThemePolicy = ThemePolicy.MERGE,
    /**
     * Interceptors every `event` action of this host's surfaces passes before the transport, in
     * list order, after the ones installed with [RenderScope.WithActionInterceptor].
     *
     * [Invariant] Read on each action, on the invoking thread; pass an immutable list.
     */
    public val actionInterceptors: List<ActionInterceptor> = emptyList(),
    /**
     * Bounds on the state an agent can build up on this host; [SurfaceHostLimits.DEFAULT] by
     * default. `SurfaceHostLimits()` is the explicit unlimited opt-in, unsafe for an untrusted
     * agent.
     */
    public val limits: SurfaceHostLimits = SurfaceHostLimits.DEFAULT,
    /**
     * How this host's surfaces treat a theme's motion; [MotionPolicy.SYSTEM] follows the platform's
     * reduce-motion setting, [MotionPolicy.REDUCED] reduces it whatever the setting says.
     *
     * [Invariant] Never turns the platform's setting off, and a [SurfaceState] with no host reads
     * [MotionPolicy.SYSTEM].
     */
    public val motionPolicy: MotionPolicy = MotionPolicy.SYSTEM,
    /**
     * Whether a `shader` brush with its own `source` text is compiled on this host; off by default.
     *
     * [Invariant] Off draws the brush's fallback with one diagnostic and compiles nothing. The
     * source and uniform caps bound size, not per-pixel cost, so turn it on only for a trusted
     * agent.
     */
    public val allowCustomShaderSource: Boolean = false,
) : FunctionHost {
    /**
     * Constructs a [SurfaceHost] bound to a single ordered list of [CatalogRegistration]s.
     *
     * Ingress validation is automatically derived from [registrations] via
     * [CatalogRegistration.toValidator], and runs [ValidationMode.STRICT] by default. A non-null
     * `modelSourcePolicy` (default deny-all; `null` opts out) wraps it in a [ModelSourceGuard].
     *
     * @throws IllegalArgumentException if [registrations] is empty.
     */
    public constructor(
        registrations: List<CatalogRegistration<CatalogRenderer>>,
        transport: SduiTransport? = null,
        allowFallbackToFirstComponentAsRoot: Boolean = false,
        validationMode: ValidationMode = ValidationMode.STRICT,
        functionRegistry: FunctionRegistry<SurfaceHost> = FunctionRegistry.default(),
        coroutineScope: CoroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob()),
        modelSourcePolicy: ModelSourcePolicy? = ModelSourcePolicy(),
        maxThemeChars: Int = DEFAULT_MAX_THEME_CHARS,
        hostTheme: ThemeSpec? = null,
        themePolicy: ThemePolicy = ThemePolicy.MERGE,
        actionInterceptors: List<ActionInterceptor> = emptyList(),
        limits: SurfaceHostLimits = SurfaceHostLimits.DEFAULT,
        motionPolicy: MotionPolicy = MotionPolicy.SYSTEM,
        allowCustomShaderSource: Boolean = false,
    ) : this(
        transport = transport,
        allowFallbackToFirstComponentAsRoot = allowFallbackToFirstComponentAsRoot,
        validator =
            CatalogRegistration.toValidator(registrations).let { derived ->
                if (modelSourcePolicy == null) derived
                else ModelSourceGuard(derived, modelSourcePolicy)
            },
        validationMode = validationMode,
        functionRegistry = functionRegistry,
        coroutineScope = coroutineScope,
        registrations = registrations.toList(),
        modelSourcePolicy = modelSourcePolicy,
        maxThemeChars = maxThemeChars,
        hostTheme = hostTheme,
        themePolicy = themePolicy,
        actionInterceptors = actionInterceptors,
        limits = limits,
        motionPolicy = motionPolicy,
        allowCustomShaderSource = allowCustomShaderSource,
    )

    internal val catalogs: HostCatalogs = HostCatalogs(validator, registrations?.toList())

    /**
     * Checks each inbound message before [apply] acts on it; null skips catalog and schema checks.
     */
    public val validator: SduiValidator?
        get() = catalogs.validator

    /** The catalogs this host renders, in order; null when none were supplied. */
    public val registrations: List<CatalogRegistration<CatalogRenderer>>?
        get() = catalogs.registrations

    /** Registered catalog renderer derived from [registrations], if configured. */
    public val registeredRenderer: CatalogRenderer?
        get() = catalogs.registeredRenderer

    /**
     * Adds [catalog] to a running validator-only host for subsequent surfaces and calls.
     *
     * Surfaces created earlier keep the catalog set held at their `createSurface`. Duplicate
     * `catalogId` leaves the host unchanged and returns an [A2uiError.CATALOG_ERROR] without
     * sending to [transport].
     *
     * @throws IllegalStateException if this host was configured with registrations or an
     *   unsupported custom validator.
     * @throws IllegalArgumentException if [catalog]'s `catalogId` is blank.
     */
    public fun addCatalog(catalog: CatalogValidator): A2uiError.Surface? =
        catalogs.addValidator(catalog)

    /**
     * Adds [registration] to a running registration-backed host for subsequent surfaces and draws.
     *
     * Surfaces created earlier keep the catalog set held at their `createSurface`. Duplicate
     * `catalogId` leaves the host unchanged and returns an [A2uiError.CATALOG_ERROR] without
     * sending to [transport].
     *
     * @throws IllegalStateException if this host was not configured with registrations or has an
     *   unsupported custom validator.
     * @throws IllegalArgumentException if [registration]'s `catalogId` is blank or precedence
     *   checks fail.
     */
    public fun addCatalog(registration: CatalogRegistration<CatalogRenderer>): A2uiError.Surface? =
        catalogs.addRegistration(registration)

    /**
     * The repaint window in milliseconds, `ceil(1000 / n)`; null when the host is not throttled.
     */
    private val repaintWindowMs: Long? = limits.maxRepaintsPerSecond?.let { (1000L + it - 1) / it }
    private val surfaceStates = mutableStateMapOf<String, SurfaceState>()
    /** Read-only view of the active surfaces; only [apply] changes them. */
    public val surfaces: Map<String, SurfaceState> = surfaceStates

    internal fun mutableSurfacesForTest(): MutableMap<String, SurfaceState> = surfaceStates

    private val pendingAgentCalls =
        PendingAgentCalls(coroutineScope, MAX_PENDING_AGENT_CALLS_PER_SURFACE).also { calls ->
            // The host is disposed when its scope's Job completes.
            coroutineScope.coroutineContext[Job]?.invokeOnCompletion { calls.dispose() }
        }

    /** Number of agent function calls in flight on this host. Test hook. */
    internal val pendingAgentCallCount: Int
        get() = pendingAgentCalls.pendingCount

    private val errors = mutableStateListOf<A2uiError>()

    /**
     * Outbound errors the host emitted. [Invariant] Read-only; holds renderer errors only. A failed
     * `callRendererFunction` is answered with a `rendererFunctionResponse` and never appears here
     * (an unheld `catalogId` is answered in `rendererFunctionResponse.error`). [Invariant] Holds at
     * most the newest 256 errors, oldest first; past that the host drops the oldest. [transport]
     * still receives every error whole, and [SduiDiagnostics] one line per error with at most 512
     * characters of its message. [Invariant] A kept error's `surfaceId` or `functionCallId` longer
     * than 64 characters is cut to 64 and `…`, with its control characters replaced; [transport]
     * carries the id whole; message and path stay whole. [Anti-Pattern] Do not keep an index or a
     * size across emissions: once full the size stays put, indexes shift.
     */
    public val emittedErrors: List<A2uiError> = errors

    /**
     * Calls the agent-side function [call] for [surfaceId] and returns the agent's answer.
     *
     * Sends one `callAgentFunction` with [functionCallId], or a host-generated one when it is null;
     * the result is the agent's [FunctionResult] or a local [FunctionResult.Failure] (see the
     * companion's failure codes). [Invariant] An identical call already in flight shares that
     * call's result; no second message is sent. [Invariant] The returned [Deferred] never completes
     * exceptionally. [Invariant] [functionCallId] is the caller's, unique host-wide: one that is
     * pending on any surface is [DUPLICATE]. A host with no [transport] answers [NO_LISTENER] at
     * once, a call made after the host's scope ended [DISPOSED], and a call in flight when it ended
     * [CANCELLED]. [Invariant] The surface is looked up in the global snapshot state, whatever
     * snapshot the caller is in: a surface deleted globally is [SURFACE_NOT_FOUND] also for a
     * composition that still shows it, and so is one created inside a mutable snapshot that has not
     * been applied. [Anti-Pattern] A [timeoutMs] of zero or less disables the timeout: such a call
     * ends only with the agent's answer, [cancelSurfaceCalls] or `deleteSurface` (which fails it
     * with [SURFACE_DELETED]), and holds one of the surface's [MAX_PENDING_AGENT_CALLS_PER_SURFACE]
     * places until then.
     */
    public fun callAgentFunction(
        surfaceId: String,
        call: String,
        args: JsonObject,
        catalogId: String?,
        timeoutMs: Long = DEFAULT_AGENT_CALL_TIMEOUT_MS,
        functionCallId: String? = null,
    ): Deferred<FunctionResult> =
        startAgentCall(surfaceId, call, args, catalogId, timeoutMs, functionCallId, true, null)

    /**
     * [callAgentFunction] with the two things the runtime's own callers choose: whether an
     * identical call in flight is joined ([share]; an action never does) and [onSettled], which
     * hears once of the call this one started (see [PendingAgentCalls]).
     */
    internal fun startAgentCall(
        surfaceId: String,
        call: String,
        args: JsonObject,
        catalogId: String?,
        timeoutMs: Long,
        functionCallId: String?,
        share: Boolean,
        onSettled: ((String?, FunctionResult) -> Unit)?,
    ): Deferred<FunctionResult> {
        if (transport == null) {
            val failure =
                FunctionResult.Failure(
                    NO_LISTENER,
                    "Agent function '${echoedId(call)}' cannot be sent: the host has no transport",
                )
            onSettled?.invoke(null, failure)
            return CompletableDeferred(failure)
        }
        val invocation = FunctionInvocation(call = call, catalogId = catalogId, args = args)
        // The surface is looked up under the table's lock: `deleteSurface` removes it first and
        // fails its calls under the same lock afterwards, so a call that sees the surface is always
        // seen by that sweep. This holds for a delete applied in the global snapshot, as
        // `apply` is called; inside a host's own mutable snapshot the sweep runs before the removal
        // is global. The global state is read: a caller in composition would otherwise see the map
        // of its own, older snapshot.
        val surfaceExists = { Snapshot.global { surfaces[surfaceId] != null } }
        return pendingAgentCalls.start(
            surfaceId,
            invocation,
            timeoutMs,
            surfaceExists,
            share,
            functionCallId,
            onSettled,
        ) { id ->
            transport.send(CallAgentFunction(surfaceId, id, invocation))
        }
    }

    /**
     * Fails every agent call pending on [surfaceId] with [CANCELLED]; the surface stays live.
     *
     * [Invariant] A cancelled call reports no error and sends nothing; a binding that read it asks
     * again on its next read, and an action or event waiting on it stops.
     */
    internal fun cancelSurfaceCalls(surfaceId: String) {
        pendingAgentCalls.failSurface(
            surfaceId,
            CANCELLED,
            "Agent function call was cancelled before the agent answered",
        )
    }

    /**
     * Rejects a surface that would hold more model viewports than [ModelSourcePolicy] permits.
     *
     * [existingModelIds] are the model nodes the surface already holds, so a delta that replaces
     * one by id does not count twice; pass an empty set when the incoming list is the whole tree.
     * Returns true when the message must be dropped, having emitted the error.
     */
    private fun exceedsModelCap(
        existingModelIds: Set<String>,
        incoming: List<JsonObject>,
        surfaceId: String,
    ): Boolean {
        val policy = modelSourcePolicy ?: return false
        val merged = existingModelIds + policy.modelNodeIds(incoming)
        if (merged.size <= policy.maxConcurrentModels) return false
        emitError(
            A2uiError.Validation(
                message =
                    "surface would hold ${merged.size} ${policy.componentName} nodes, " +
                        "over the ${policy.maxConcurrentModels} allowed",
                surfaceId = surfaceId,
                path = "/components",
            )
        )
        return true
    }

    /**
     * Whether [incoming], merged by id over the [held] ids, would put a surface past
     * [SurfaceHostLimits.maxComponentsPerSurface], or carries more entries than that by itself;
     * emits the error when it does.
     *
     * [Invariant] Judged on the message as sent, before any walk or validation: the entry count
     * first, then distinct ids, each read by [componentIdOf] as it is stored.
     */
    private fun exceedsComponentLimit(
        held: Set<String>,
        incoming: List<JsonObject>,
        surfaceId: String,
    ): Boolean {
        val max = limits.maxComponentsPerSurface ?: return false
        val total =
            if (incoming.size > max) {
                incoming.size
            } else {
                held.size + incoming.mapNotNull { componentIdOf(it) }.toSet().count { it !in held }
            }
        if (total <= max) return false
        emitError(
            A2uiError.Validation(
                message = "surface would hold $total components, over the $max allowed",
                surfaceId = surfaceId,
                path = "/components",
            )
        )
        return true
    }

    /**
     * Applies an incoming [A2uiMessage] across the surface registry.
     *
     * [Invariant] Callable from any thread. Messages are applied one at a time, in the order the
     * calls arrived, so one caller's order holds on every surface; an `updateComponents` or
     * `updateDataModel` for a surface that an earlier message deleted is reported
     * [SURFACE_NOT_FOUND]. [Invariant] With one caller at a time the message is applied when the
     * call returns. A call that finds another thread applying returns at once; its message is
     * applied by a caller that is applying, that thread or a later one. With concurrent callers any
     * of them may return before its own message is applied, and every message is applied by the
     * time all calls in progress have returned. A call made from inside an apply (a transport or
     * diagnostics sink calling back) is applied after the current message and before the outer call
     * returns. [Invariant] An applying caller runs the messages of the others, with their
     * validator, transport and diagnostics calls, on its own thread, for as long as others keep
     * calling. At most 8192 messages wait for it (not counting the one being applied); a call that
     * finds 8192 waiting is refused, neither queued nor applied, and reported as a
     * `MESSAGES_REFUSED` error, also from a sink calling back. With one caller and no sink calling
     * back the bound is never reached, and [limits] does not set it. If applying a message throws,
     * the rest are still applied; each throwable is also reported through [SduiDiagnostics] as one
     * line naming its class only, and that caller gets the first throwable, later ones suppressed
     * on it; it may come from another caller's message. [Anti-Pattern] Do not call it from an
     * [SduiDiagnostics] handler: [SduiDiagnostics.report] swallows what its handler throws.
     * [Anti-Pattern] Do not call it inside a mutable snapshot other than the global one: messages
     * of other callers would be applied in that snapshot too, and this call's message may be
     * applied outside it. [Anti-Pattern] Do not apply a `deleteSurface` inside a mutable snapshot
     * of your own: the surface leaves the registry for other threads only when that snapshot is
     * applied, but its pending agent calls are failed now, so a call another thread starts in
     * between finds the surface and stays pending until its timeout (never, with a timeout of 0).
     *
     * A host with [limits] judges them after the surface-id checks and before the rules below.
     * [Invariant] Every rule and limit reads the applied state, the surface as the earlier messages
     * left it, and not what Compose shows: on a host with [SurfaceHostLimits.maxRepaintsPerSecond]
     * the shown state trails it by up to one window (see [SurfaceState.components]) and the message
     * is still applied when the call returns.
     *
     * With [ValidationMode.STRICT] and no [validator] only the integrity rules below and the limits
     * run: no catalog or schema check, which needs [registrations] or [validator].
     *
     * Ingress integrity; each fault is reported through [emittedErrors] and the transport:
     * - Every host: a `createSurface` for a held `surfaceId` is `INTEGRITY_ERROR` and the first
     *   surface is kept; an `updateComponents` or `updateDataModel` for a surface that does not
     *   exist is [SURFACE_NOT_FOUND]; JSON nested past [MAX_NESTING_DEPTH] levels from the message,
     *   or a chain of component references more than it levels below the root, drops it with
     *   `RECURSION_LIMIT_EXCEEDED`; an id carried twice in one message is `DUPLICATE_COMPONENT_ID`,
     *   which STRICT drops and LENIENT applies with the last one winning; a
     *   `createSurface.metadata.extensions` key that is not a UAX #31 identifier, or starts with
     *   `@`, is `VALIDATION_FAILED` at `/metadata/extensions/<key>`, which STRICT drops and LENIENT
     *   only reports; a component `metadata` that is not an object of `extensions`, or whose
     *   extensions hold more than 16 entries, a key that is not an identifier or an entry over 4096
     *   characters or deeper than [MAX_JSON_DEPTH], is one `VALIDATION_FAILED` per message at
     *   `/components/<i>/metadata/...` (the first fault), which STRICT drops and LENIENT applies
     *   with the faulty components' `metadata` removed.
     * - STRICT: a component id that is not an identifier, or an `updateDataModel.path` that is not
     *   RFC 6901 syntax, drops the message with `VALIDATION_FAILED`. The path is checked before the
     *   surface lookup, so a malformed path for an unknown surface reports only this error.
     * - STRICT with a [validator]: the surface's components overlaid with the message must hold no
     *   self-reference, cycle or dangling child (over [SduiValidator.childReferences]), and the
     *   message must carry no component unreachable from the root; else it is dropped with the
     *   matching code. While a turn is open ([beginTurn]) a dangling child is not judged: it is
     *   pending, and [endTurn] reports it.
     *
     * [Invariant] Only the message's own components are judged for reachability: one already on the
     * surface that an update detaches stays there, unrendered. Under a [ValidationConfig] (see the
     * overload) every component of the surface is judged. [Invariant] Each rule emits at most one
     * error per message, listing at most 8 offending ids cut to 64 characters. [Invariant] The
     * chain-length rule rejects early what it can see; it can undercount a chain that runs through
     * a reference cycle. The bound that always holds is `RenderScope`'s: nothing renders deeper
     * than [MAX_NESTING_DEPTH]. [Anti-Pattern] Do not stream a parent before its children to a
     * STRICT validating host that has no turn signal: the dangling child drops the message. Send
     * them together, or give the host [beginTurn] and [endTurn].
     *
     * A `callRendererFunction` is answered asynchronously on [coroutineScope] with a
     * `rendererFunctionResponse` sent through [transport]; an `agentFunctionResponse` whose id is
     * not pending is dropped to [SduiDiagnostics]. [Invariant] An `updateDataModel` whose write the
     * data model refuses ([DataModel.trySet]) emits one `VALIDATION_FAILED` error at `/path` with
     * detail code `data_write_rejected` (on the wire `DATA_ERROR`; a value nested past the
     * recursion limit stays `VALIDATION_FAILED`), in every validation mode, and leaves the data
     * model unchanged; it never throws. [Invariant] A `createSurface` whose `catalogId` is outside
     * the validator's non-empty `supportedCatalogIds` is refused with a `CATALOG_ERROR` ("Catalog
     * not found") and no surface is created; a host with no validator checks nothing. [Invariant]
     * An `updateComponents` with no `root` is refused only in STRICT; elsewhere it is held until
     * `root` arrives. [Invariant] A component with two or more validation errors also gets one
     * summary `VALIDATION_FAILED` at `/components/<i>`.
     */
    public fun apply(message: A2uiMessage): Unit = enqueue(InboxItem.Message(message, null))

    /**
     * Applies [message] like [apply], except that this one message runs STRICT, whatever the host's
     * [validationMode], with the graph rules [validationConfig] relaxes.
     *
     * [Invariant] The config holds for this message only; the next [apply] runs under the host's
     * own rules again, also when this one throws. [Invariant] Reachability is judged over every
     * component of the surface, not only the message's, and an open turn ([beginTurn]) does not
     * defer a dangling child: [validationConfig]'s flags decide. [endTurn] still reports per the
     * host's own mode. [Invariant] Catalog and schema validation stay STRICT under any config; the
     * config comes from application code and is never read from the wire. A host with no
     * [validator] judges no self-reference, cycle, dangling or orphan rule, so the flags change
     * nothing there.
     */
    public fun apply(message: A2uiMessage, validationConfig: ValidationConfig): Unit =
        enqueue(InboxItem.Message(message, validationConfig))

    /**
     * Marks the agent's turn as open. While it is open, a STRICT host with a [validator] accepts a
     * component whose child has not arrived yet (`DANGLING_REFERENCE` is not judged) and draws the
     * child as pending. Idempotent. Ordered with [apply]; counts toward the same 8192 waiting
     * bound. A message applied with a [ValidationConfig] is judged by its flags and is not
     * deferred.
     *
     * [Invariant] A host that is never given [beginTurn] behaves as before: a dangling child drops
     * the message at once.
     */
    public fun beginTurn(): Unit = enqueue(InboxItem.Boundary(open = true))

    /**
     * Marks the agent's turn as ended; a no-op when none is open. On a STRICT host with a
     * [validator], each surface a message of the turn touched that still holds a child that is not
     * on it gets one `DANGLING_REFERENCE` error, and every missing child then draws the Missing
     * placeholder instead of the loading slot. [Invariant] Nothing is rolled back and a child sent
     * in a later turn still attaches. A message applied with a [ValidationConfig] was judged by its
     * flags, and is reported here per the host's own mode. Ordered with [apply].
     */
    public fun endTurn(): Unit = enqueue(InboxItem.Boundary(open = false))

    private fun enqueue(item: InboxItem) {
        // Queued before it is counted, so the caller that is applying always finds one item per
        // count. A refusal is reported while the taken item's slot is free, then the item runs.
        if (inbox.trySend(item).isFailure) {
            refused.fetchAndIncrement()
            if (waiting.load() == 0) reportRefused()
            return
        }
        if (waiting.fetchAndIncrement() != 0) return
        var failure: Throwable? = null
        do {
            try {
                val queued = takeQueued()
                val report = runCatching(::reportRefused)
                when (queued) {
                    is InboxItem.Message -> applyNow(queued.message, queued.validationConfig)
                    is InboxItem.Boundary -> if (queued.open) openTurn() else closeTurn()
                }
                report.getOrThrow()
            } catch (e: Throwable) {
                SduiDiagnostics.report(drainFailureLine(e))
                val first = failure
                // A throwable cannot suppress itself: one rethrown by a later message is kept once.
                if (first == null) failure = e else if (e !== first) first.addSuppressed(e)
            }
        } while (waiting.decrementAndFetch() != 0)
        reportRefused()
        failure?.let { throw it }
    }

    private sealed interface InboxItem {
        class Message(val message: A2uiMessage, val validationConfig: ValidationConfig?) : InboxItem

        class Boundary(val open: Boolean) : InboxItem
    }

    private val inbox = Channel<InboxItem>(MAX_WAITING_MESSAGES)
    private val waiting = AtomicInt(0)
    private val refused = AtomicInt(0)

    private fun reportRefused() {
        val n = refused.exchange(0)
        if (n > 0)
            emitError(A2uiError.Surface(MESSAGES_REFUSED, waitingMessagesRefused(n), "global"))
    }

    private fun takeQueued(): InboxItem = inbox.tryReceive().getOrThrow()

    /** Open-turn state; touched only by the drain. */
    private var turnOpen = false

    /**
     * The regex matching work of every surface this host holds, one token bucket refilled by time
     * and its ingress leaf `pattern` tests; see [RegexStepBudget]. Shared, so that deleting and
     * creating a surface, or holding many, buys no more work than the one bucket. A test replaces
     * it to use a clock it controls.
     */
    internal var regexBudget = RegexStepBudget()
    internal val pureCalls = PureCallMemo()

    /** Surfaces a message of the open turn applied to; never more than the held surfaces. */
    internal val touchedInTurn = mutableSetOf<String>()

    /**
     * True after a turn ended on a STRICT host with a validator, until the next turn opens: a child
     * that is not on the surface then draws the Missing placeholder, not the loading slot. Host
     * wide, so a missing child in a slot the dangling rule does not read also turns Missing.
     */
    internal var missingChildrenFailed: Boolean by mutableStateOf(false)
        private set

    private val judgesTurns: Boolean
        get() = catalogs.snapshotValidator() != null && validationMode == ValidationMode.STRICT

    private fun openTurn() {
        // A turn that is already open keeps what it touched: the transport opens it on every event.
        if (turnOpen) return
        turnOpen = true
        touchedInTurn.clear()
        if (judgesTurns) missingChildrenFailed = false
    }

    private fun closeTurn() {
        if (!turnOpen) return
        turnOpen = false
        val touched = touchedInTurn.toList()
        touchedInTurn.clear()
        if (!judgesTurns) return
        missingChildrenFailed = true
        for (surfaceId in touched) {
            val surface = surfaces[surfaceId] ?: continue
            val surfaceValidator = catalogs.validatorForSurface(surfaceId) ?: continue
            val props = surface.heldComponents.mapValues { (_, node) -> node.props }
            ComponentIntegrity.graphErrors(
                    props,
                    emptySet(),
                    null,
                    surfaceId,
                    declaredChildren = { surfaceValidator.childReferences(it, surface.catalogId) },
                    valueProperties = { surfaceValidator.valueProperties(it, surface.catalogId) },
                    childField = { node, id ->
                        surfaceValidator.childReferenceField(node, id, surface.catalogId)
                    },
                )
                .firstOrNull { it.code == A2uiError.DANGLING_REFERENCE }
                ?.let { emitError(it) }
        }
    }

    /**
     * Applies one message; only [apply] calls it, for one message at a time. A non-null [config]
     * makes this call STRICT with its graph relaxations; it is a parameter, never host state.
     */
    private fun applyNow(message: A2uiMessage, config: ValidationConfig?) {
        val mode = if (config != null) ValidationMode.STRICT else validationMode
        when (message) {
            is CreateSurface -> {
                if (surfaces.containsKey(message.surfaceId)) {
                    val error =
                        A2uiError.Surface(
                            code = A2uiError.INTEGRITY_ERROR,
                            message =
                                "Surface with id '${echoedId(message.surfaceId)}' already exists and must be deleted before recreating",
                            surfaceId = message.surfaceId,
                        )
                    emitError(error)
                    return
                }
                val liveValidator = catalogs.snapshotValidator()
                // A catalog the validating host does not hold is refused, as for
                // callRendererFunction; a host with no validator or no catalog checks nothing.
                val supportedCatalogs = liveValidator?.supportedCatalogIds.orEmpty()
                val requestedCatalog = message.catalogId
                if (
                    supportedCatalogs.isNotEmpty() &&
                        requestedCatalog != null &&
                        requestedCatalog !in supportedCatalogs
                ) {
                    emitError(
                        unheldCatalogError(liveValidator, requestedCatalog, message.surfaceId)
                    )
                    return
                }
                // The limits come before the per-message walks, so they also bound what those walks
                // cost.
                val maxSurfaces = limits.maxSurfaces
                if (maxSurfaces != null && surfaces.size >= maxSurfaces) {
                    emitError(
                        A2uiError.Surface(
                            code = SURFACE_LIMIT_EXCEEDED,
                            message =
                                "The host holds $maxSurfaces surfaces, the most it allows; delete one before creating another",
                            surfaceId = message.surfaceId,
                        )
                    )
                    return
                }
                if (
                    exceedsComponentLimit(
                        emptySet(),
                        message.components.orEmpty(),
                        message.surfaceId,
                    )
                )
                    return
                val maxModelBytes = limits.maxDataModelBytes
                val createdModel = message.dataModel
                if (
                    maxModelBytes != null &&
                        createdModel != null &&
                        encodedBytes(createdModel, stopAbove = maxModelBytes.toLong()) >
                            maxModelBytes
                ) {
                    emitError(
                        A2uiError.Validation(
                            message = "data model is more than $maxModelBytes bytes",
                            surfaceId = message.surfaceId,
                            path = "/dataModel",
                        )
                    )
                    return
                }

                val metadataErrors = mutableListOf<A2uiError.Validation>()
                message.metadata?.extensions?.let {
                    validateMetadataExtensionKeys(
                        it,
                        message.surfaceId,
                        "/metadata/extensions",
                        metadataErrors,
                    )
                }
                metadataErrors.forEach { emitError(it) }
                if (metadataErrors.isNotEmpty() && mode == ValidationMode.STRICT) return

                var effectiveComponents = message.components
                if (
                    effectiveComponents != null &&
                        rejectsMessage(effectiveComponents, message.surfaceId, mode)
                )
                    return
                if (effectiveComponents != null) {
                    effectiveComponents =
                        ingressComponents(
                            effectiveComponents,
                            message.surfaceId,
                            mode,
                            message.catalogId,
                            liveValidator,
                            ::emitError,
                        ) ?: return
                }
                if (liveValidator != null && effectiveComponents != null) {
                    val validation =
                        validateIngressTree(
                            liveValidator,
                            effectiveComponents,
                            message.surfaceId,
                            mode,
                            message.catalogId,
                            regexBudget,
                        )
                    emitValidationErrors(
                        validation.errors,
                        effectiveComponents,
                        MAX_EMITTED_ERRORS,
                        ::emitError,
                    )
                    if (!validation.isValid && mode == ValidationMode.STRICT) {
                        if (validation.errors.isEmpty()) {
                            SduiDiagnostics.report(
                                "AnySDUI: [VALIDATION_FAILED] Validation failed for surface '${echoedId(message.surfaceId)}' in STRICT mode"
                            )
                        }
                        return
                    }
                    effectiveComponents = validation.validComponents
                    val scopeErrors =
                        IndexScopeCheck.check(effectiveComponents, emptyMap(), message.surfaceId)
                    scopeErrors.forEach { emitError(it) }
                    if (scopeErrors.isNotEmpty() && mode == ValidationMode.STRICT) return
                }

                if (
                    effectiveComponents != null &&
                        exceedsModelCap(emptySet(), effectiveComponents, message.surfaceId)
                ) {
                    return
                }

                if (!effectiveComponents.isNullOrEmpty()) {
                    val hasRoot = effectiveComponents.any {
                        componentIdOf(it) == "root"
                    }
                    if (!hasRoot && !allowFallbackToFirstComponentAsRoot) {
                        val error =
                            A2uiError.Validation(
                                message =
                                    "Missing root component: component tree for surface '${echoedId(message.surfaceId)}' has no component with id 'root'",
                                surfaceId = message.surfaceId,
                                path = "/components",
                            )
                        emitError(error)
                        return
                    }
                    val candidate = effectiveComponents.associateByComponentId()
                    val rootId = if (hasRoot) "root" else candidate.keys.firstOrNull()
                    if (
                        rejectsGraph(
                            candidate,
                            candidate.keys,
                            rootId,
                            message.surfaceId,
                            message.catalogId,
                            mode,
                            config,
                            liveValidator,
                        )
                    )
                        return
                }

                // A theme that fails its checks is dropped, never the surface (RFC-0004 A.3); the
                // surface then renders with the host theme. A theme whose only errors are under
                // `motion` keeps everything but `motion` (RFC-0006 MD-7). Other extension keys are
                // validated and retained by filterRetainedExtensions (RFC-0013 §4).
                val themeCheck =
                    agentThemeCheck(
                        message,
                        maxThemeChars,
                        heldCatalogIn(liveValidator, message.catalogId),
                    )
                themeCheck.errors.forEach { emitError(it) }

                val syntaxFilteredExtensions =
                    message.metadata?.extensions?.let { ext ->
                        if (metadataErrors.isEmpty()) ext
                        else
                            JsonObject(
                                ext.filterKeys { key ->
                                    !key.startsWith("@") && isUax31Identifier(key)
                                }
                            )
                    }
                val retainedExtensions =
                    filterRetainedExtensions(syntaxFilteredExtensions, message.surfaceId)
                retainedExtensions.errors.forEach { emitError(it) }

                val surfaceState =
                    SurfaceState(
                        surfaceId = message.surfaceId,
                        catalogId = message.catalogId,
                        transport = transport,
                        allowFallbackToFirstComponentAsRoot = allowFallbackToFirstComponentAsRoot,
                        host = this,
                        maxThemeChars = maxThemeChars,
                    )
                val keptTheme = themeCheck.theme
                val effectiveExtensions =
                    buildMap<String, JsonElement> {
                        putAll(retainedExtensions.entries)
                        val themeElement =
                            when {
                                themeCheck.errors.isEmpty() ->
                                    message.metadata?.extensions?.get(CreateSurface.ANYSDUI_THEME)
                                else -> keptTheme
                            }
                        if (themeElement != null) {
                            put(CreateSurface.ANYSDUI_THEME, themeElement)
                        }
                    }
                val effectiveMsg =
                    message.copy(
                        components = effectiveComponents,
                        metadata =
                            effectiveExtensions
                                .takeIf { it.isNotEmpty() }
                                ?.let { A2uiMetadata(JsonObject(it)) },
                    )
                surfaceState.apply(effectiveMsg)
                catalogs.recordSurfaceValidator(message.surfaceId, liveValidator)
                surfaceStates[message.surfaceId] = surfaceState
                if (turnOpen) touchedInTurn.add(message.surfaceId)
                // The surface was shown at once; its first update waits for the window.
                if (repaintWindowMs != null && surfaceState.openRepaintWindow()) {
                    launchRepaintTick(surfaceState)
                }
            }
            is DeleteSurface -> {
                val surface = surfaceStates.remove(message.surfaceId)
                catalogs.removeSurfaceValidator(message.surfaceId)
                touchedInTurn.remove(message.surfaceId)
                // The sweep follows only a removal that succeeded, whatever the surface's own
                // apply does.
                try {
                    surface?.apply(message)
                } finally {
                    pendingAgentCalls.failSurface(
                        message.surfaceId,
                        SURFACE_DELETED,
                        "Surface '${echoedId(message.surfaceId)}' was deleted before the agent answered",
                    )
                }
            }
            is UpdateComponents -> {
                val surface = surfaces[message.surfaceId]
                if (surface == null) {
                    emitUnknownSurface(message.surfaceId, "updateComponents")
                } else {
                    val surfaceValidator = catalogs.validatorForSurface(message.surfaceId)
                    var effectiveComponents = message.components
                    // The applied state, read once: the shown one may trail it.
                    val held = surface.heldComponents
                    val heldRoot = surface.heldRootComponentId
                    if (exceedsComponentLimit(held.keys, effectiveComponents, message.surfaceId))
                        return
                    if (rejectsMessage(effectiveComponents, message.surfaceId, mode)) return
                    effectiveComponents =
                        ingressComponents(
                            effectiveComponents,
                            message.surfaceId,
                            mode,
                            surface.catalogId,
                            surfaceValidator,
                            ::emitError,
                        ) ?: return
                    val existing by lazy { held.mapValues { (_, node) -> node.props } }
                    if (surfaceValidator != null) {
                        val validation =
                            validateIngressTree(
                                surfaceValidator,
                                effectiveComponents,
                                message.surfaceId,
                                mode,
                                surface.catalogId,
                                regexBudget,
                            )
                        emitValidationErrors(
                            validation.errors,
                            effectiveComponents,
                            MAX_EMITTED_ERRORS,
                            ::emitError,
                        )
                        if (!validation.isValid && mode == ValidationMode.STRICT) {
                            if (validation.errors.isEmpty()) {
                                SduiDiagnostics.report(
                                    "AnySDUI: [VALIDATION_FAILED] Validation failed for surface '${echoedId(message.surfaceId)}' in STRICT mode"
                                )
                            }
                            return
                        }
                        effectiveComponents = validation.validComponents
                        val scopeErrors =
                            IndexScopeCheck.checkIfUsed(
                                effectiveComponents,
                                { existing },
                                message.surfaceId,
                            )
                        scopeErrors.forEach { emitError(it) }
                        if (scopeErrors.isNotEmpty() && mode == ValidationMode.STRICT) return
                    }

                    val graph =
                        if (repaintWindowMs != null || config != null) null
                        else HeldComponentGraph.of(surface, held, surfaceValidator, mode)
                    val existingModelIds =
                        HeldComponentGraph.modelIds(graph, held, modelSourcePolicy?.componentName)
                    if (exceedsModelCap(existingModelIds, effectiveComponents, message.surfaceId)) {
                        return
                    }

                    val hasRoot = effectiveComponents.any {
                        componentIdOf(it) == "root"
                    }
                    // Only STRICT refuses a rootless update; LENIENT holds it until `root` arrives.
                    if (
                        !hasRoot &&
                            heldRoot == null &&
                            !allowFallbackToFirstComponentAsRoot &&
                            mode == ValidationMode.STRICT
                    ) {
                        val error =
                            A2uiError.Validation(
                                message =
                                    "Missing root component: component update for surface '${echoedId(message.surfaceId)}' contains no component with id 'root'",
                                surfaceId = message.surfaceId,
                                path = "/components",
                            )
                        emitError(error)
                        return
                    }
                    val batch = effectiveComponents.associateByComponentId()
                    val rootId = if (hasRoot) "root" else heldRoot ?: batch.keys.firstOrNull()
                    val clean = graph?.isClean(batch, rootId, turnOpen) == true
                    if (
                        !clean &&
                            rejectsGraph(
                                existing + batch,
                                batch.keys,
                                rootId,
                                message.surfaceId,
                                surface.catalogId,
                                mode,
                                config,
                                surfaceValidator,
                            )
                    )
                        return
                    val effectiveMsg = message.copy(components = effectiveComponents)
                    applyToSurface(surface, effectiveMsg)
                    if (clean) surface.heldGraph = graph?.applied(batch, surface.heldComponents)
                    if (turnOpen) touchedInTurn.add(message.surfaceId)
                }
            }
            is UpdateDataModel -> {
                if (
                    mode == ValidationMode.STRICT && !ComponentIntegrity.isJsonPointer(message.path)
                ) {
                    emitError(
                        A2uiError.Validation(
                            message =
                                "Invalid path syntax: updateDataModel path '${echoedId(message.path)}' is not an RFC 6901 JSON Pointer: " +
                                    "it must be empty or start with '/', with '~' only as '~0' or '~1'",
                            surfaceId = message.surfaceId,
                            path = "/path",
                            detailCode = A2uiError.INVALID_VALUE,
                        )
                    )
                    return
                }
                val surface = surfaces[message.surfaceId]
                if (surface == null) emitUnknownSurface(message.surfaceId, "updateDataModel")
                else applyToSurface(surface, message)
            }
            is CallRendererFunction -> {
                handleCallRendererFunction(message)
            }
            is AgentFunctionResponse -> {
                // An agent failure never poses as a local cancellation, which would hide it and
                // send the call again.
                val result =
                    (message.result as? FunctionResult.Failure)
                        ?.takeIf { it.code in SILENT_CODES }
                        ?.let { FunctionResult.Failure(A2uiError.EXECUTION_ERROR, it.message) }
                        ?: message.result
                if (!pendingAgentCalls.complete(message.functionCallId, result)) {
                    SduiDiagnostics.report(
                        "AnySDUI: dropping agentFunctionResponse for unknown functionCallId '${echoedId(message.functionCallId)}'"
                    )
                }
            }
            else -> {
                // Handled elsewhere or no-op
            }
        }
    }

    /**
     * Hands an `updateComponents` or `updateDataModel` to [surface]: applied at once on a host with
     * no repaint limit; on one with it, applied or staged by [SurfaceState.applyThrottled], with a
     * tick launched when a window opened and a refused data write reported after the surface's lock
     * is released.
     */
    private fun applyToSurface(surface: SurfaceState, message: A2uiMessage) {
        if (repaintWindowMs == null) {
            surface.apply(message)
            return
        }
        val result = surface.applyThrottled(message)
        // The tick first: a throwing report must not leave the window open with no tick.
        if (result.windowOpened) launchRepaintTick(surface)
        result.refusal?.let { reportRejectedDataWrite(surface.surfaceId, it) }
    }

    /**
     * Ends [surface]'s open window after one repaint window: publishes what was staged, and when
     * that published something and the scope is alive, opens the next window.
     *
     * [Invariant] Started undispatched, so the `try` is entered before a cancellation can land and
     * the `finally` always runs, also on a scope that is already cancelled or cancelled mid-window:
     * then it publishes at once and no window is kept. It applies no message, touches no queue and
     * sends nothing, so it is not one of [apply]'s callers.
     */
    private fun launchRepaintTick(surface: SurfaceState) {
        val window = repaintWindowMs ?: return
        coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                delay(window)
            } finally {
                if (surface.endRepaintWindow(coroutineScope.isActive)) launchRepaintTick(surface)
            }
        }
    }

    /**
     * Runs an agent's `callRendererFunction` and answers it with a `rendererFunctionResponse`:
     * `value` on success, `error{INVALID_FUNCTION_CALL}` when the function is unknown,
     * renderer-only, requires a user activation, or the catalog is not held, and
     * `error{EXECUTION_ERROR}` when the handler throws. [Invariant] A throwing handler's exception
     * message, cut to 513 characters in all, is sent to the agent after the fixed prefix: a handler
     * must not put a secret in it.
     *
     * [Invariant] The agent may call a function only if the registry allows it and, where this host
     * holds function metadata for the catalog the call names ([heldFunctions]), that catalog
     * declares it and not as `rendererOnly`. The catalog narrows the registry and never widens it,
     * and a function is not reachable through a held catalog that does not declare it.
     *
     * A `catalogId` outside the validator's non-empty `supportedCatalogIds` is answered with
     * `rendererFunctionResponse.error{INVALID_FUNCTION_CALL, "Catalog not found: <id>"}` (spec
     * "Error Handling"), the id cut to 64 characters. A host with no validator, or an empty id
     * list, does not resolve catalogs.
     *
     * [Invariant] A held catalog that declares a `protocolVersion` other than the message's is
     * answered with `INVALID_FUNCTION_CALL` ("... does not match message protocol version ..."); an
     * undeclared version is unchecked, and `v1.0` does not equal `1.0`. [Invariant] Where the held
     * catalog declares the function, an argument whose kind its argument schema refuses (see
     * [argsTypeMismatch]) is answered with `INVALID_FUNCTION_CALL` and the handler never runs; a
     * host with no held declaration does not check. This runs after the boundary and the
     * user-activation checks and before the handler, so on a `HOST_ONLY` host a theme call whose
     * argument has a refused kind is answered here, with a text that repeats no agent value; the
     * handler's own policy text answers every other call.
     *
     * [Invariant] After those checks and before [argsTypeMismatch], the arguments are evaluated by
     * [evaluateCallArgs]: a `{"@path"}` reads the data model of the surface named by
     * [CallRendererFunction.surfaceId] and nothing when it is null, and the handler and the kind
     * check get the evaluated arguments. Its refusals (an unknown surface, a path read on a
     * `sendDataModel` false surface, a stopped evaluation, arguments over [MAX_CALL_ARGS_BYTES])
     * are `INVALID_FUNCTION_CALL`, and the handler never runs. [Invariant] The caller and catalog
     * checks above cover every call evaluated for the arguments too, a nested `@call` and a
     * template part: one that is `rendererOnly`, requires a user activation, or names a catalog the
     * host does not hold is answered `INVALID_FUNCTION_CALL`, before any `EXECUTION_ERROR`, and
     * runs nothing. [Invariant] On a `HOST_ONLY` host `setTheme` and `setThemeMode` skip that step:
     * they reach their handler's one fixed policy reply whatever `surfaceId` and arguments the call
     * carries.
     */
    private fun handleCallRendererFunction(message: CallRendererFunction) {
        val liveValidator = catalogs.snapshotValidator()
        val catalogId = message.callFunction.catalogId
        val held = liveValidator?.supportedCatalogIds.orEmpty()
        if (held.isNotEmpty() && catalogId !in held) {
            respondWithFailure(
                message.functionCallId,
                "Catalog not found: ${echoedId(catalogId)}",
            )
            return
        }
        val heldVersion = heldCatalogIn(liveValidator, catalogId)?.protocolVersion
        if (heldVersion != null && heldVersion != message.version) {
            respondWithFailure(
                message.functionCallId,
                "Catalog '${echoedId(catalogId)}' protocol version '${echoedId(heldVersion)}' does not match message protocol version '${echoedId(message.version)}'.",
            )
            return
        }
        val call = message.callFunction.call
        val fn = functionRegistry.get(call)
        if (fn == null) {
            // The name is the agent's here; past this point it is a registered function's.
            respondWithFailure(message.functionCallId, "Function not found: ${echoedId(call)}")
            return
        }
        val declared = heldFunctionsIn(liveValidator, catalogId)
        if (declared != null && call !in declared) {
            respondWithFailure(message.functionCallId, "Function not found: ${echoedId(call)}")
            return
        }
        heldAgentCallRefusal(call, fn, liveValidator, catalogId)?.let {
            respondWithFailure(message.functionCallId, it)
            return
        }
        // A locked theme call gets its one fixed reply from the handler, before any lookup or read.
        val args =
            if (themePolicy == ThemePolicy.HOST_ONLY && call in THEME_FUNCTIONS) {
                message.callFunction.args
            } else {
                evaluateCallArgs(message, call, liveValidator) ?: return
            }
        declared?.get(call)?.let { definition ->
            argsTypeMismatch(definition.argsSchema, args, call)?.let {
                respondWithFailure(message.functionCallId, it)
                return
            }
        }

        coroutineScope.launch {
            val value =
                try {
                    fn.handler.invoke(args, this@SurfaceHost)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // A handler's text can carry the agent's arguments: cut like a diagnostics
                    // line.
                    respondWithFailure(
                        message.functionCallId,
                        EXECUTION_ERROR_PREFIX +
                            echoedText(
                                e.message ?: "Function '$call' failed",
                                MAX_DIAGNOSTIC_ERROR_CHARS - EXECUTION_ERROR_PREFIX.length,
                            ),
                        A2uiError.EXECUTION_ERROR,
                    )
                    return@launch
                }
            transport?.send(
                RendererFunctionResponse(message.functionCallId, FunctionResult.Value(value))
            )
        }
    }

    internal fun respondWithFailure(
        functionCallId: String,
        message: String,
        code: String = A2uiError.INVALID_FUNCTION_CALL,
    ) {
        SduiDiagnostics.report("AnySDUI: [$code] ${diagnosticText(message)}")
        transport?.send(
            RendererFunctionResponse(functionCallId, FunctionResult.Failure(code, message))
        )
    }

    /**
     * Reports an update addressed to a surface that was never created or is already deleted; the
     * two are one lookup.
     */
    private fun emitUnknownSurface(surfaceId: String, messageKind: String) {
        emitError(
            A2uiError.Surface(
                SURFACE_NOT_FOUND,
                "Surface '${echoedId(surfaceId)}' does not exist; $messageKind was not applied",
                surfaceId,
            )
        )
    }

    /**
     * Emits the faults visible in [components] alone and returns true when the message must be
     * dropped: always for JSON nested past [MAX_NESTING_DEPTH] from the message, in STRICT also for
     * a duplicate or non-identifier id.
     */
    private fun rejectsMessage(
        components: List<JsonObject>,
        surfaceId: String,
        mode: ValidationMode,
    ): Boolean {
        val strict = mode == ValidationMode.STRICT
        val errors =
            ComponentIntegrity.messageErrors(
                components,
                surfaceId,
                MAX_NESTING_DEPTH,
                checkIdentifiers = strict,
            )
        errors.forEach { emitError(it) }
        return errors.any { it.code == A2uiError.RECURSION_LIMIT_EXCEEDED } ||
            (strict && errors.isNotEmpty())
    }

    /**
     * Emits the faults of the [candidate] graph (the surface's components overlaid with the
     * message) and returns true when the message must be dropped. Chain length is checked on every
     * host; the self-reference, cycle, dangling and orphan rules only in [mode] STRICT with a
     * [validator], which alone knows the catalogs' child slots. A non-null [config] judges every
     * component of [candidate] for reachability, drops the errors its flags allow and skips the
     * open-turn deferral.
     */
    private fun rejectsGraph(
        candidate: Map<String, JsonObject>,
        messageIds: Set<String>,
        rootId: String?,
        surfaceId: String,
        catalogId: String?,
        mode: ValidationMode,
        config: ValidationConfig?,
        surfaceValidator: SduiValidator?,
    ): Boolean {
        val errors =
            listOfNotNull(ComponentIntegrity.depthError(candidate, surfaceId, MAX_NESTING_DEPTH))
                .toMutableList()
        if (surfaceValidator != null && mode == ValidationMode.STRICT) {
            val graph =
                ComponentIntegrity.graphErrors(
                    candidate,
                    // A config judges the whole surface; the host's own rules, the message.
                    if (config != null) candidate.keys else messageIds,
                    rootId,
                    surfaceId,
                    declaredChildren = { surfaceValidator.childReferences(it, catalogId) },
                    valueProperties = { surfaceValidator.valueProperties(it, catalogId) },
                    childField = { node, id ->
                        surfaceValidator.childReferenceField(node, id, catalogId)
                    },
                )
            errors +=
                if (config != null)
                    graph.filter {
                        !(config.allowDanglingReferences &&
                            it.code == A2uiError.DANGLING_REFERENCE) &&
                            !(config.allowOrphanComponents &&
                                it.code == A2uiError.ORPHANED_COMPONENT)
                    }
                // An open turn waits for the child; closeTurn reports what never arrived.
                else if (turnOpen) graph.filter { it.code != A2uiError.DANGLING_REFERENCE }
                else graph
        }
        errors.forEach { emitError(it) }
        return errors.isNotEmpty()
    }

    /**
     * Reports an `updateDataModel` whose write the surface's [DataModel] refused
     * ([DataModel.trySet] gives the [reason]); the data model is unchanged. Reported in every
     * validation mode, since nothing was written. [Invariant] A value nested past the data model's
     * recursion limit has detail code `invalid_value` and goes out as `VALIDATION_FAILED`; every
     * other refusal has `data_write_rejected` and goes out as `DATA_ERROR`.
     */
    internal fun reportRejectedDataWrite(surfaceId: String, reason: String) {
        emitError(
            A2uiError.Validation(
                message = "updateDataModel refused: $reason",
                surfaceId = surfaceId,
                path = "/path",
                detailCode =
                    if (DataModel.RECURSION_LIMIT_PHRASE in reason) A2uiError.INVALID_VALUE
                    else A2uiError.DATA_WRITE_REJECTED,
            )
        )
    }

    /**
     * Reports a `createSurface` whose data model [SurfaceState] dropped ([reason] says why); the
     * surface was created with an empty one. Reported in every validation mode, since the model was
     * not installed.
     */
    internal fun reportDroppedDataModel(surfaceId: String, reason: String) {
        emitError(
            A2uiError.Validation(
                message = "createSurface data model dropped: $reason",
                surfaceId = surfaceId,
                path = "/dataModel",
                detailCode = A2uiError.DATA_WRITE_REJECTED,
            )
        )
    }

    /**
     * Reports to the agent the [failure] that stopped the evaluation of a value of [surfaceId], as
     * an `EXPRESSION_ERROR` or `CATALOG_ERROR` [A2uiError.Surface].
     *
     * [Invariant] Sent once per surface, reader ([readerId], 0 for a read with no reader), code and
     * message: composition evaluates the same value again on every pass, and two placements that
     * fail the same way each report. The reader is a number, never the object, so the ledger keeps
     * no placement alive. Sent through [transport] and [SduiDiagnostics] only, never kept in
     * [emittedErrors], because composition calls it. The message repeats no data value. After
     * [MAX_REMEMBERED_EVALUATION_FAILURES] distinct failures a further one is not sent, whatever
     * its surface; each surface (up to as many) is then sent one `EXPRESSION_ERROR` saying so. Safe
     * to call from several threads: each failure is sent at most once.
     */
    internal fun reportEvaluationFailure(
        surfaceId: String,
        failure: EvaluationFailure,
        readerId: Long = 0,
    ) {
        val code =
            when (failure.kind) {
                EvaluationFailureKind.EXPRESSION -> A2uiError.EXPRESSION_ERROR
                EvaluationFailureKind.CATALOG -> A2uiError.CATALOG_ERROR
            }
        sendOnce(evaluationLedger, surfaceId, code, failure.message, readerId = readerId)
    }

    /**
     * Reports to the agent that the routed call [call] of [surfaceId] failed with [failure], once
     * per call: as a [A2uiError.FunctionCall] `EXPRESSION_ERROR` carrying the call's
     * [functionCallId] when it has one (the agent's own error, or a timeout), and otherwise as a
     * [A2uiError.Surface] `EXPRESSION_ERROR` (no transport, call limit, duplicate id).
     *
     * [Invariant] Says nothing for a cancellation: [CANCELLED], [DISPOSED], [SURFACE_DELETED] and
     * [SURFACE_NOT_FOUND] mean the surface or host no longer wants the answer. The text is the
     * failure's own message, which for the agent's error is the agent's text, cut to
     * [MAX_DIAGNOSTIC_ERROR_CHARS] characters; it repeats no data value of the renderer. Outside
     * the ledger: each call reports at most once and a call is made for a user action or a binding
     * value that changed, so the count follows the calls.
     */
    internal fun reportRoutedFailure(
        surfaceId: String,
        call: String,
        functionCallId: String?,
        failure: FunctionResult.Failure,
    ) {
        if (failure.code in SILENT_CODES) return
        val text = echoedText(failure.message, MAX_DIAGNOSTIC_ERROR_CHARS)
        emitError(
            if (functionCallId != null)
                A2uiError.FunctionCall(A2uiError.EXPRESSION_ERROR, text, functionCallId)
            else A2uiError.Surface(A2uiError.EXPRESSION_ERROR, text, surfaceId),
            "Function '${echoedId(call)}' failed with ${echoedId(failure.code)}: $text",
        )
    }

    /**
     * Reports to the agent, as a [A2uiError.Surface] with [code], something the renderer found
     * while drawing or running an action: an unknown component type, a reference cycle, an
     * activation-gated call refused for a missing activation.
     *
     * [Invariant] Sent once per surface, code and message, through [transport] only, never kept in
     * [emittedErrors], because composition calls it; the caller logs its own diagnostic line. The
     * bound is the one of [reportEvaluationFailure], on a ledger of its own: at most
     * [MAX_REMEMBERED_EVALUATION_FAILURES] distinct sends plus one `EXPRESSION_ERROR` notice per
     * surface for the host's lifetime, shared by every caller of this function. Many unknown
     * components can use it up, and a long-lived host then sends no new one (the cycle and
     * activation-refusal diagnostics still log; the unknown-type line is logged only when a send is
     * admitted); an evaluation failure is never silenced by it. Safe to call from several threads.
     * Returns whether the ledger admitted a send (the report or the overflow notice), so a caller
     * can bound its own diagnostic line the same way.
     */
    internal fun reportOnce(surfaceId: String, code: String, message: String): Boolean =
        sendOnce(renderLedger, surfaceId, code, message, log = false)

    private fun sendOnce(
        ledger: SendOnceLedger,
        surfaceId: String,
        code: String,
        message: String,
        log: Boolean = true,
        readerId: Long = 0,
    ): Boolean {
        val error = ledger.admit(surfaceId, code, message, readerId) ?: return false
        if (log) SduiDiagnostics.report("AnySDUI: [${error.code}] ${diagnosticText(error.message)}")
        transport?.send(error)
        return true
    }

    /**
     * Remembers what was sent, to send each [admit]ted error once: up to
     * [MAX_REMEMBERED_EVALUATION_FAILURES] distinct surface, code and message triples; past that,
     * each surface (up to as many) is admitted one `EXPRESSION_ERROR` naming [subject].
     */
    private class SendOnceLedger(private val subject: String) {
        private class Entries(val keys: Set<String>, val overflowed: Set<String>)

        private val entries = AtomicReference(Entries(emptySet(), emptySet()))

        /** The error to send for the triple, or null when it was sent or the ledger is full. */
        fun admit(
            surfaceId: String,
            code: String,
            message: String,
            readerId: Long = 0,
        ): A2uiError.Surface? {
            val key = "$surfaceId\u0000$readerId\u0000$code\u0000$message"
            var overflowNotice = false
            while (true) {
                val seen = entries.load()
                if (key in seen.keys) return null
                val next: Entries
                if (seen.keys.size < MAX_REMEMBERED_EVALUATION_FAILURES) {
                    next = Entries(seen.keys + key, seen.overflowed)
                } else {
                    if (
                        surfaceId in seen.overflowed ||
                            seen.overflowed.size >= MAX_REMEMBERED_EVALUATION_FAILURES
                    )
                        return null
                    next = Entries(seen.keys, seen.overflowed + surfaceId)
                    overflowNotice = true
                }
                if (entries.compareAndSet(seen, next)) break
                overflowNotice = false
            }
            return if (overflowNotice)
                A2uiError.Surface(
                    A2uiError.EXPRESSION_ERROR,
                    "More than $MAX_REMEMBERED_EVALUATION_FAILURES distinct $subject were reported; further ones are not",
                    surfaceId,
                )
            else A2uiError.Surface(code, message, surfaceId)
        }
    }

    private val evaluationLedger = SendOnceLedger("evaluation failures")

    private val renderLedger = SendOnceLedger("render reports")

    /**
     * Sends [error] to the transport and keeps it in [emittedErrors], writing one diagnostic line
     * that carries [diagnostic] (the error's own message by default) and is never sent.
     *
     * [Invariant] May run on a handler's coroutine; it writes [emittedErrors] in the global
     * snapshot.
     */
    internal fun emitError(error: A2uiError, diagnostic: String = error.message) {
        errors.add(error.withCutIds())
        while (errors.size > MAX_EMITTED_ERRORS) errors.removeAt(0)
        SduiDiagnostics.report("AnySDUI: [${error.code}] ${diagnosticText(diagnostic)}")
        transport?.send(error)
    }

    private val model3dControllers = mutableMapOf<String, Model3dCameraController>()

    /**
     * Registers a mounted 3D model viewport's [controller] under [componentId].
     *
     * [Invariant] Returns an unregister closure that detaches the controller upon composable
     * disposal. [SideEffects] Replaces any previous controller registered under [componentId].
     */
    public fun registerModel3dController(
        componentId: String,
        controller: Model3dCameraController,
    ): () -> Unit {
        model3dControllers[componentId] = controller
        return {
            if (model3dControllers[componentId] === controller) {
                model3dControllers.remove(componentId)
            }
        }
    }

    /**
     * Resolves the active [Model3dCameraController] registered for [componentId], or null if
     * unmounted.
     */
    override fun getModel3dController(componentId: String): Model3dCameraController? =
        model3dControllers[componentId]

    /**
     * What the agent-callable `setTheme` runs: applies [theme] to the surface [surfaceId] (the
     * first surface when null) under this host's [themePolicy] and [hostTheme]. A host's own path
     * is `SurfaceState.updateTheme`.
     */
    override fun applyAgentTheme(surfaceId: String?, theme: ThemeSpec): AgentThemeResult {
        val surface = getSurface(surfaceId) ?: return AgentThemeResult.NO_SUCH_SURFACE
        return if (surface.applyAgentTheme(theme, themePolicy, hostTheme)) AgentThemeResult.APPLIED
        else AgentThemeResult.REFUSED_BY_POLICY
    }

    /**
     * What the agent-callable `setThemeMode` runs, as [applyAgentTheme]. A host's own path is
     * `SurfaceState.updateMode`.
     */
    override fun applyAgentMode(surfaceId: String?, mode: ThemeMode): AgentThemeResult {
        val surface = getSurface(surfaceId) ?: return AgentThemeResult.NO_SUCH_SURFACE
        return if (surface.applyAgentMode(mode, themePolicy)) AgentThemeResult.APPLIED
        else AgentThemeResult.REFUSED_BY_POLICY
    }

    /**
     * What `openUrl` runs: offers [destination] on the surface of the user-activated action this
     * coroutine was started for, where the confirmation prompt is drawn.
     *
     * [Invariant] The surface is the activation's, never looked up by id; a coroutine the runtime
     * did not start for a user gesture has none, and nothing is shown. [Anti-Pattern] Calling this
     * from a function of your own with text that did not come out of [urlHandOffHost]:
     * [destination] is shown to the user as given, and nothing here checks it or ties it to what
     * [open] does. A coroutine a handler leaves running keeps the activation, and with it this
     * prompt.
     */
    override suspend fun offerUrlHandOff(destination: String, open: () -> Unit): UrlHandOffResult {
        val activation =
            currentCoroutineContext()[UserActivation] ?: return UrlHandOffResult.NO_USER_ACTIVATION
        return if (activation.surface.offerUrlHandOff(UrlHandOff(destination, open)))
            UrlHandOffResult.OFFERED
        else UrlHandOffResult.ANOTHER_WAITING
    }

    /**
     * Resolves a surface state by ID, or returns the primary active surface if [surfaceId] is null.
     */
    public fun getSurface(surfaceId: String? = null): SurfaceState? {
        return if (surfaceId != null) {
            surfaces[surfaceId]
        } else {
            surfaces.values.firstOrNull()
        }
    }

    public companion object {
        /**
         * Surface-error code of a `createSurface` refused because the host already holds
         * [SurfaceHostLimits.maxSurfaces].
         */
        public const val SURFACE_LIMIT_EXCEEDED: String = "SURFACE_LIMIT_EXCEEDED"

        /**
         * Default [maxThemeChars] for the agent theme on both paths, in UTF-16 characters (64 KB).
         */
        public const val DEFAULT_MAX_THEME_CHARS: Int = 64 * 1024

        /** Default [callAgentFunction] timeout, in milliseconds. */
        public const val DEFAULT_AGENT_CALL_TIMEOUT_MS: Long = 10_000L

        /**
         * Ceiling on [callAgentFunction] calls in flight per surface; one more fails with
         * [CALL_LIMIT_EXCEEDED].
         */
        public const val MAX_PENDING_AGENT_CALLS_PER_SURFACE: Int = 16

        /** Most errors [emittedErrors] retains; the host drops the oldest past it. */
        internal const val MAX_EMITTED_ERRORS: Int = 256

        /** Most messages [apply] holds for the applying caller; the next call is refused. */
        internal const val MAX_WAITING_MESSAGES: Int = 8192

        internal const val MESSAGES_REFUSED: String = "MESSAGES_REFUSED"

        /**
         * Local [callAgentFunction] failure code: the agent did not answer in time (upstream's
         * code).
         */
        public const val TIMEOUT: String = "TIMEOUT"

        /**
         * Local [callAgentFunction] failure code: the surface already has the maximum number of
         * calls in flight.
         */
        public const val CALL_LIMIT_EXCEEDED: String = "CALL_LIMIT_EXCEEDED"

        /**
         * Local [callAgentFunction] failure code: the surface was deleted while the call was
         * pending.
         */
        public const val SURFACE_DELETED: String = "SURFACE_DELETED"

        /**
         * Local [callAgentFunction] failure code: the call was cancelled while pending, because its
         * surface's calls were cancelled or the host's scope ended (upstream's code).
         */
        public const val CANCELLED: String = "CANCELLED"

        /**
         * Local [callAgentFunction] failure code: the call was made after the host's scope ended
         * (upstream's code).
         */
        public const val DISPOSED: String = "DISPOSED"

        /**
         * Local [callAgentFunction] failure code: the host has no transport to send the call
         * through (upstream's code).
         */
        public const val NO_LISTENER: String = "NO_LISTENER"

        /**
         * Local [callAgentFunction] failure code: the `functionCallId` given is already pending
         * (upstream's code).
         */
        public const val DUPLICATE: String = "DUPLICATE"

        /**
         * No surface with that id exists: the local [callAgentFunction] failure code, and the
         * `error` code [apply] emits for an `updateComponents` or `updateDataModel` addressed to an
         * unknown or deleted surface.
         */
        public const val SURFACE_NOT_FOUND: String = A2uiError.SURFACE_NOT_FOUND

        /**
         * [MAX_COMPONENT_NESTING_DEPTH], under the name hosts know: what [apply] accepts and
         * `RenderScope` draws.
         */
        public const val MAX_NESTING_DEPTH: Int = MAX_COMPONENT_NESTING_DEPTH

        /**
         * Most component placements one composition of a surface holds. The root, each rendered
         * child reference (a child named twice is two placements; its missing, cycle or depth
         * placeholder counts) and each template row take one; a template slot's own placeholder
         * takes none. `RenderScope` draws the error component for the placement past it, composes
         * no more of that child list, and reports through `SduiDiagnostics` at most once per
         * composition pass (a release re-arms the report for the next newly refused placement).
         * Enforced at render time on every host, whatever [apply] accepted.
         */
        public const val MAX_RENDERED_COMPONENTS: Int = 5_000

        private const val MAX_REMEMBERED_EVALUATION_FAILURES = 64

        /** The failure codes of a routed call that mean nobody wants the answer any more. */
        private val SILENT_CODES = setOf(CANCELLED, DISPOSED, SURFACE_DELETED, SURFACE_NOT_FOUND)
    }
}

private const val THEME_EXTENSION_PATH = "/metadata/extensions/${CreateSurface.ANYSDUI_THEME}"

/**
 * Checks the agent theme [message] carries in `metadata.extensions.anysdui_theme`, in this order,
 * stopping at the first that fails: its nesting against [MAX_JSON_DEPTH] (before anything measures
 * the theme as text), its size against [maxThemeChars], that it is an object, [checkThemeSpec],
 * then [catalog]'s `$defs.ThemeSpec` through [CatalogValidator.agentThemeSchemaErrors]. The errors
 * are empty when there is no theme or it passes; the schema check is skipped when [catalog] is null
 * or holds no schema, so no defect is reported twice. The one check of a `createSurface` theme,
 * behind both entry points that take that message, [SurfaceHost.apply] and [SurfaceState.apply];
 * [SurfaceState.apply] passes no [catalog]. `setTheme` runs the nesting, size and object checks on
 * its own argument, then [checkThemeSpec], and never the schema check.
 *
 * [Invariant] Errors that all lie under `/motion` (RFC-0006 MD-7), from the spec check or the
 * schema, drop `motion` alone: [ThemeCheck.theme] is the theme without it and
 * [ThemeCheck.motionDropped] is true. Any other error leaves [ThemeCheck.theme] null, and the theme
 * is dropped. [ThemeCheck.theme] is also null when there is no theme.
 */
@OptIn(AnysduiInternalApi::class)
internal fun agentThemeCheck(
    message: CreateSurface,
    maxThemeChars: Int,
    catalog: CatalogValidator? = null,
): ThemeCheck {
    val theme =
        message.metadata?.extensions?.get(CreateSurface.ANYSDUI_THEME)
            ?: return ThemeCheck(emptyList(), null, false)
    val check =
        themeObjectCheck(
            theme,
            maxThemeChars,
            message.surfaceId,
            THEME_EXTENSION_PATH,
            CreateSurface.ANYSDUI_THEME,
        )
    val checked = check.theme
    if (checked == null || catalog == null) return check
    val schemaErrors =
        catalog.agentThemeSchemaErrors(checked, message.surfaceId, THEME_EXTENSION_PATH)
    if (schemaErrors.isEmpty()) return check
    val motionPath = "$THEME_EXTENSION_PATH/motion"
    val onlyMotion = schemaErrors.all {
        it.path == motionPath || it.path.startsWith("$motionPath/")
    }
    val errors = check.errors + schemaErrors
    return if (onlyMotion) {
        ThemeCheck(errors, JsonObject(checked.filterKeys { it != "motion" }), true)
    } else {
        ThemeCheck(errors, null, false)
    }
}

/**
 * Most characters of an error's text that one diagnostics line repeats; the error itself is sent
 * whole and kept with its message whole.
 */
@AnysduiInternalApi public const val MAX_DIAGNOSTIC_ERROR_CHARS: Int = 512

/**
 * The start of the `EXECUTION_ERROR` message of a throwing handler; the handler's text follows, cut
 * so the whole message is at most `MAX_DIAGNOSTIC_ERROR_CHARS + 1` characters.
 */
private const val EXECUTION_ERROR_PREFIX = "An error occurred during function execution. "

/** The functions a `HOST_ONLY` host's theme policy refuses before they read an argument. */
private val THEME_FUNCTIONS = setOf("setTheme", "setThemeMode")

/**
 * Most bytes the evaluated arguments of one `callRendererFunction` may take as compact JSON, the 1
 * MB frame limit the transport applies by default: an argument that reads a large subtree is not
 * copied once per reference into a handler.
 */
internal const val MAX_CALL_ARGS_BYTES = 1024 * 1024L

/**
 * [text] for a diagnostics line: [echoedText] at [MAX_DIAGNOSTIC_ERROR_CHARS] characters, so an
 * error whose message carries an agent's text cannot forge, hide or flood a log. Shared so that
 * AnySDUI's transport in another module writes a peer's text into diagnostics by the same rule.
 * [Invariant] The failure response a handler's exception gets (`FunctionResult.Failure`) is cut by
 * the same rule, so the agent reads back at most 512 characters of its own text, `…` after them,
 * with replacement characters in place of controls.
 */
@AnysduiInternalApi
public fun diagnosticText(text: String): String = echoedText(text, MAX_DIAGNOSTIC_ERROR_CHARS)
