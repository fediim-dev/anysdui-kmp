package dev.fediim.anysdui.runtime

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import dev.fediim.anysdui.protocol.FunctionInvocation
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.validation.CallableFrom
import dev.fediim.anysdui.validation.CatalogResolution
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ChecksEvaluator
import dev.fediim.anysdui.validation.CompositeCatalogValidator
import dev.fediim.anysdui.validation.ExpressionFunctions
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.resolveCatalog
import dev.fediim.anysdui.validation.validation.FunctionDefinition
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The pending-call map behind [SurfaceHost.callAgentFunction] (RFC-0004 A.5): renderer → agent
 * calls awaiting an `agentFunctionResponse`.
 *
 * [Invariant] Entries are indexed by `functionCallId`, and an id names at most one entry host-wide:
 * a caller's id that is held on any surface is refused with `DUPLICATE`, and a generated
 * `agent_call_<n>` skips held ids. A call that shares is also indexed by what makes two calls
 * identical, and only those are ever joined; a call that does not share is never joined and never
 * shadows a shared one. [Invariant] Every [Deferred] handed out completes exactly once: with the
 * agent's result, or with a local [FunctionResult.Failure] (timeout, call limit, cancelled, deleted
 * surface, disposed). It never completes exceptionally. [Invariant] A call's `onSettled` runs once,
 * before its [Deferred] completes, with the call's id (null when the call was refused before it had
 * one) and the result; a call that joined another has none. [Invariant] Safe from any thread: map
 * mutations run under an internal spin lock, and deferreds complete outside it.
 */
@OptIn(ExperimentalAtomicApi::class)
internal class PendingAgentCalls(
    private val coroutineScope: CoroutineScope,
    private val maxPerSurface: Int,
) {
    /** What makes two in-flight calls identical, so the second one shares the first's result. */
    private data class Identity(
        val surfaceId: String,
        val call: String,
        val catalogId: String?,
        val args: JsonObject,
    )

    private class Entry(
        val surfaceId: String,
        val functionCallId: String,
        val identity: Identity?,
        val deferred: CompletableDeferred<FunctionResult>,
        val onSettled: ((String?, FunctionResult) -> Unit)?,
    ) {
        var timeoutJob: Job? = null
    }

    private val lock = AtomicInt(0)
    private val byId = HashMap<String, Entry>()
    private val shared = HashMap<Identity, Entry>()
    private val perSurface = HashMap<String, Int>()
    private var nextId = 0L
    private var disposed = false

    private inline fun <T> locked(block: () -> T): T {
        while (!lock.compareAndSet(0, 1)) {
            // Spin: every critical section only reads or edits the maps.
        }
        try {
            return block()
        } finally {
            lock.store(0)
        }
    }

    /** Removes [entry] from every index; true when it was held. Call under the lock. */
    private fun unlink(entry: Entry): Boolean {
        if (byId[entry.functionCallId] !== entry) return false
        byId.remove(entry.functionCallId)
        if (entry.identity != null && shared[entry.identity] === entry)
            shared.remove(entry.identity)
        val left = (perSurface[entry.surfaceId] ?: 1) - 1
        if (left <= 0) perSurface.remove(entry.surfaceId) else perSurface[entry.surfaceId] = left
        return true
    }

    private fun refusal(code: String, message: String) = FunctionResult.Failure(code, message)

    /**
     * Starts a call on [surfaceId], or joins an identical one already in flight when [share].
     *
     * [send] receives the new call's `functionCallId` and must deliver the `callAgentFunction`; it
     * is not invoked when the call is shared or refused. A [timeoutMs] of zero or less disables the
     * timeout. A [functionCallId] is used as given; null generates one. [Invariant] Refused, in
     * this order, with no entry left: a disposed table (`DISPOSED`), a missing surface
     * (`SURFACE_NOT_FOUND`), a [functionCallId] already held (`DUPLICATE`), then a surface at its
     * call limit (`CALL_LIMIT_EXCEEDED`); a join is answered before the limit. [surfaceExists] is
     * asked under the table's lock, before anything is stored: a caller that removes its surface
     * before it calls [failSurface] therefore never leaves an entry for a removed surface.
     * [Anti-Pattern] [surfaceExists] runs inside the lock: it must only read, and never call back
     * into this table. It must read state every thread sees at once (the global snapshot, not the
     * caller's own): a caller in composition holds a snapshot that can be older than the removal.
     */
    fun start(
        surfaceId: String,
        invocation: FunctionInvocation,
        timeoutMs: Long,
        surfaceExists: () -> Boolean,
        share: Boolean = true,
        functionCallId: String? = null,
        onSettled: ((String?, FunctionResult) -> Unit)? = null,
        send: (functionCallId: String) -> Unit,
    ): Deferred<FunctionResult> {
        val identity = Identity(surfaceId, invocation.call, invocation.catalogId, invocation.args)
        var started: Entry? = null
        var refused: FunctionResult.Failure? = null
        val deferred = locked {
            val inFlight = if (share) shared[identity] else null
            val failure =
                when {
                    disposed ->
                        refusal(
                            SurfaceHost.DISPOSED,
                            "Agent function '${echoedId(invocation.call)}' was called after the host was disposed",
                        )
                    !surfaceExists() ->
                        refusal(
                            SurfaceHost.SURFACE_NOT_FOUND,
                            "Surface '${echoedId(surfaceId)}' does not exist",
                        )
                    functionCallId != null && functionCallId in byId ->
                        refusal(
                            SurfaceHost.DUPLICATE,
                            "A call with functionCallId '${echoedId(functionCallId)}' is already pending",
                        )
                    inFlight != null -> null
                    (perSurface[surfaceId] ?: 0) >= maxPerSurface ->
                        refusal(
                            SurfaceHost.CALL_LIMIT_EXCEEDED,
                            "Surface '${echoedId(surfaceId)}' already has $maxPerSurface agent function calls in flight",
                        )
                    else -> null
                }
            when {
                failure != null -> {
                    refused = failure
                    CompletableDeferred(failure)
                }
                inFlight != null -> inFlight.deferred
                else -> {
                    var id = functionCallId
                    while (id == null || (functionCallId == null && id in byId)) {
                        id = "agent_call_${nextId++}"
                    }
                    val entry =
                        Entry(
                            surfaceId,
                            id,
                            if (share) identity else null,
                            CompletableDeferred(),
                            onSettled,
                        )
                    byId[id] = entry
                    if (share) shared[identity] = entry
                    perSurface[surfaceId] = (perSurface[surfaceId] ?: 0) + 1
                    started = entry
                    entry.deferred
                }
            }
        }
        refused?.let { failure ->
            // A refused call has no id and no entry; the callback still hears of it, once.
            settle(null, failure, onSettled, null)
        }
        val entry = started ?: return deferred
        if (timeoutMs > 0) {
            entry.timeoutJob = coroutineScope.launch {
                delay(timeoutMs)
                if (locked { unlink(entry) }) {
                    finish(
                        entry,
                        FunctionResult.Failure(
                            SurfaceHost.TIMEOUT,
                            "Agent function '${echoedId(invocation.call)}' did not answer within $timeoutMs ms",
                        ),
                    )
                }
            }
        }
        send(entry.functionCallId)
        return deferred
    }

    /** Number of calls in flight. Test hook. */
    val pendingCount: Int
        get() = locked { byId.size }

    /**
     * Completes the call [functionCallId] with [result]; false when no such call is pending (it was
     * answered, timed out, cancelled or never existed).
     */
    fun complete(functionCallId: String, result: FunctionResult): Boolean {
        val entry = locked { byId[functionCallId]?.also { unlink(it) } } ?: return false
        finish(entry, result)
        return true
    }

    /**
     * Fails every call pending on exactly [surfaceId] with [code]; calls on other surfaces are
     * untouched.
     */
    fun failSurface(surfaceId: String, code: String, message: String) {
        val removed = locked {
            byId.values.filter { it.surfaceId == surfaceId }.onEach { unlink(it) }
        }
        for (entry in removed) finish(entry, FunctionResult.Failure(code, message))
    }

    /**
     * Ends the table: every call in flight is failed with `CANCELLED`, and a later [start] is
     * refused with `DISPOSED`. Idempotent.
     */
    fun dispose() {
        val removed = locked {
            disposed = true
            byId.values.toList().onEach { unlink(it) }
        }
        for (entry in removed) {
            finish(
                entry,
                FunctionResult.Failure(
                    SurfaceHost.CANCELLED,
                    "Agent function call was cancelled: the host was disposed",
                ),
            )
        }
    }

    /** Settles a removed [entry]: its timeout is stopped, then its callback and deferred run. */
    private fun finish(entry: Entry, result: FunctionResult) {
        entry.timeoutJob?.cancel()
        settle(entry.functionCallId, result, entry.onSettled, entry.deferred)
    }

    private fun settle(
        id: String?,
        result: FunctionResult,
        onSettled: ((String?, FunctionResult) -> Unit)?,
        deferred: CompletableDeferred<FunctionResult>?,
    ) {
        try {
            onSettled?.invoke(id, result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            SduiDiagnostics.report("AnySDUI: an agent call callback failed: ${e::class.simpleName}")
        } finally {
            deferred?.complete(result)
        }
    }
}

/**
 * The functions the held catalog [catalogId] declares, or null when this host has no function
 * metadata for it: no validator for that id, a validator built without a catalog document, or a
 * catalog with no functions.
 *
 * [Invariant] Reads only catalogs configured on the host or added via [SurfaceHost.addCatalog]
 * (RFC-0004 A.5); nothing an agent sends changes the result.
 */
internal fun SurfaceHost.heldFunctions(catalogId: String?): Map<String, FunctionDefinition>? =
    heldFunctionsIn(catalogs.snapshotValidator(), catalogId)

/**
 * The catalog validator this host holds under [catalogId], or null when it holds none.
 *
 * [Invariant] Reads only catalogs configured on the host or added via [SurfaceHost.addCatalog]
 * (RFC-0004 A.5); nothing an agent sends changes the result. Unwraps [ModelSourceGuard],
 * [LiveCatalogValidator], and [CompositeCatalogValidator].
 */
internal fun SurfaceHost.heldCatalog(catalogId: String?): CatalogValidator? =
    heldCatalogIn(catalogs.snapshotValidator(), catalogId)

/**
 * Why a call of [surface] that names [callCatalogId] (null when it names none) resolves to no
 * catalog, or null when it does (v1.0): a name the surface's held catalogs do not contain is
 * "Catalog not found", and no name on a surface with no default catalog is "has no default
 * catalogId". A call never inherits the catalog of the call that holds it.
 *
 * [Invariant] Reads the catalog set held for [surface] at its `createSurface`; a host or surface
 * with no validator or no catalog resolves nothing. The text is [resolveCatalog]'s, the one the
 * validator gives, and repeats an id cut like [echoedId] does.
 */
internal fun SurfaceHost.catalogFailure(surface: SurfaceState, callCatalogId: String?): String? {
    val held = catalogs.validatorForSurface(surface.surfaceId)?.supportedCatalogIds.orEmpty()
    if (held.isEmpty()) return null
    val resolution =
        resolveCatalog(
            callCatalogId?.let { JsonPrimitive(it) },
            surface.catalogId,
            held,
            surface.surfaceId,
            "The call",
        )
    return (resolution as? CatalogResolution.Unresolved)?.message
}

/**
 * Whether this host holds function metadata for any catalog; nothing an agent sends changes the
 * result.
 */
internal fun SurfaceHost.holdsFunctionMetadata(): Boolean {
    fun any(validator: SduiValidator?): Boolean =
        when (validator) {
            is CatalogValidator -> validator.functionDefinitions.isNotEmpty()
            is CompositeCatalogValidator ->
                validator.validators.any { it.functionDefinitions.isNotEmpty() }
            is ModelSourceGuard -> any(validator.delegate)
            is LiveCatalogValidator -> any(validator.current)
            else -> false
        }
    return any(catalogs.snapshotValidator())
}

/** Where a call by name is run (RFC-0004 A.5), as [routingOf] decides it. */
internal sealed interface Routing {
    /** The renderer implements the function: it runs here and nothing is sent. */
    data object Local : Routing

    /**
     * The call goes to the agent as `callAgentFunction`, naming [catalogId] (null when the call and
     * the surface name none); [definition] is the held catalog's declaration, null for an
     * undeclared name.
     */
    data class Agent(val catalogId: String?, val definition: FunctionDefinition?) : Routing

    /** The call is neither run nor sent; [message] says why and repeats only a sanitized name. */
    data class Refused(val message: String) : Routing
}

/**
 * Decides where the call [name] in the catalog [catalogId] goes, in this order: a `@` name is never
 * routed ([Routing.Local] when the renderer implements it, otherwise refused); a function the held
 * catalog or the registry declares `agentOnly` is refused ([rendererCallRefusal]) even when the
 * renderer implements it; a function the renderer implements is [Routing.Local]; a declared
 * function that requires a user activation is refused unless [userActivated]; every other name goes
 * to the agent, declared or not (spec "Function Location Resolution & Fallback Routing", RFC-0004
 * A.5).
 *
 * [Invariant] Reads only host-held catalogs (at construction or via [SurfaceHost.addCatalog]).
 * [Invariant] A host with a validator that holds function metadata has already refused an name
 * reaches the agent only on a host with no validator or no function metadata. The activation
 * refusal says "requires user activation; it was not sent", the text a binding shows.
 */
internal fun SurfaceHost.routingOf(
    name: String,
    catalogId: String?,
    userActivated: Boolean,
): Routing {
    if (name.startsWith("@")) {
        return if (name in ExpressionFunctions.DEFAULT) Routing.Local
        else Routing.Refused("Function '${echoedId(name)}' is not a known system function.")
    }
    rendererCallRefusal(name, catalogId)?.let {
        return Routing.Refused(it)
    }
    val local =
        name == "formatString" ||
            // `openUrl` is in the expression table only to validate its URL: it is local when the
            // registry holds it.
            (name in expressionFunctions && name != "openUrl") ||
            name in ChecksEvaluator.FUNCTION_NAMES ||
            functionRegistry.get(name) != null
    if (local) return Routing.Local
    val definition = heldFunctions(catalogId)?.get(name)
    if (definition != null && definition.requiresUserActivation && !userActivated) {
        return Routing.Refused(
            "Function '${echoedId(name)}' requires user activation; it was not sent."
        )
    }
    return Routing.Agent(catalogId, definition)
}

/**
 * Why the renderer may not evaluate the bound call [name] against the held catalog [catalogId], or
 * null when it may.
 *
 * [Invariant] A function that the held catalog or the host's function registry declares `agentOnly`
 * is refused whether or not the renderer implements it; the text repeats only the sanitized name.
 */
internal fun SurfaceHost.rendererCallRefusal(name: String, catalogId: String?): String? {
    val agentOnly =
        heldFunctions(catalogId)?.get(name)?.allowedCallers == CallableFrom.AGENT_ONLY ||
            functionRegistry.get(name)?.callableFrom == CallableFrom.AGENT_ONLY
    return if (agentOnly) {
        "Function '${echoedId(name)}' cannot be called by renderer (allowedCallers is agentOnly)."
    } else null
}

/**
 * The answers to function calls routed to the agent, one per binding site, so a synchronous read in
 * composition has the previous answer to show while a new call is pending (RFC-0004 A.5).
 *
 * [Invariant] A site calls again only when its invocation (name, catalog, evaluated arguments)
 * changes; an answered or failed call is not repeated. A failure sets the answer to null; an answer
 * to a superseded invocation is dropped. A call that was cancelled (`CANCELLED`, `DISPOSED` or a
 * deleted surface) clears the site's invocation without waking its readers, so the next read of the
 * site calls again. [Invariant] A success is also kept in a cache of the table, keyed by the
 * invocation: a site that starts an invocation the cache holds takes the answer and sends nothing.
 * The cache holds at most [MAX_CACHED] entries, the oldest evicted first, and an entry only when
 * its encoded arguments and answer come to [MAX_CACHED_BYTES] or less; a larger answer reaches its
 * site uncached. [clear] empties it. [Invariant] At most [maxSites] sites are kept at a time. A
 * further site has no value and starts no call, and the first one refused is reported. A refused
 * read made in composition is made again once [release] has freed a site. [Invariant] [clear] frees
 * every site. [release] frees a site once no reader claims it, except one a read with no reader
 * created and one a reader claimed after its own release; those wait for [clear]. [release] never
 * frees a site another reader still claims: that reader would create it again and call again.
 * [Invariant] [read] runs on the composing thread; an answer may arrive on any thread, and [clear]
 * may run on any thread. An answer is not lost with a discarded composition and is never seen stale
 * through an older snapshot.
 */
@OptIn(ExperimentalAtomicApi::class, ExperimentalCoroutinesApi::class)
internal class AgentCallValues(private val maxSites: Int = 256) {

    companion object {
        /** Most settled answers kept per table. */
        const val MAX_CACHED = 256

        /** Most encoded bytes of one cached entry: its arguments plus its answer (64 KiB). */
        const val MAX_CACHED_BYTES = 64L * 1024

        private val CANCELLATIONS =
            setOf(SurfaceHost.CANCELLED, SurfaceHost.DISPOSED, SurfaceHost.SURFACE_DELETED)
    }

    /**
     * The fields are plain and guarded by the lock, not snapshot state: that is what keeps an
     * answer out of a discarded pass and out of an older snapshot's view. [answers] counts the
     * answers and failures the site accepted after `start` returned; raising it in the global
     * snapshot is what recomposes the readers.
     */
    private class Site(val answers: MutableState<Int>) {
        var invocation: FunctionInvocation? = null
        var pending = false
        var failed = false
        var answer: JsonElement? = null

        /** Set when the site left the table: an answer still in flight for it is dropped. */
        var freed = false

        /**
         * The placements that read the site; with none left, and [kept] false, the site is freed.
         */
        val readers = HashSet<Any>()

        /**
         * Created by a read with no reader: nothing can tell when that read ends, so the site stays
         * until [clear].
         */
        var kept = false
    }

    private val lock = AtomicInt(0)
    private val sites = LinkedHashMap<Any, Site>()
    private val held = HashMap<Any, MutableSet<Any>>() // a reader's site keys
    private val cache = LinkedHashMap<FunctionInvocation, JsonElement>()
    private var nextReaderId = 0L
    private var refusalReported = false

    /** Whether a read was refused since the last site was freed; [freed] is raised only then. */
    private var refusedSinceFree = false

    /** Counts the times a refused read could succeed again; a refused read subscribes to it. */
    private val freed: MutableState<Int> = newCounter()

    private inline fun <T> locked(block: () -> T): T {
        while (!lock.compareAndSet(0, 1)) {
            // Spin: every critical section only reads or edits the table.
        }
        try {
            return block()
        } finally {
            lock.store(0)
        }
    }

    /**
     * The answer of [site], or null when it has none: no answer yet, the last call failed, or the
     * table is full. Starts [invocation] through [start] when it differs from the site's last one.
     * While that call is pending the result is the previous answer, or null when [keepPrevious] is
     * false. [reader] claims the site until its [release]; a site created with no reader is kept
     * until [clear].
     */
    fun read(
        site: Any,
        invocation: FunctionInvocation,
        reader: Any? = null,
        keepPrevious: Boolean = true,
        start: (FunctionInvocation) -> Deferred<FunctionResult>,
    ): JsonElement? {
        val entry =
            locked { sites[site]?.also { claim(site, it, reader) } }
                ?: (if (locked { isFull() }) null
                    else Site(newCounter())) // the counter is allocated outside the lock
                    ?.let { fresh ->
                        locked {
                            (sites[site]
                                    ?: if (isFull()) null
                                    else
                                        fresh.also {
                                            it.kept = reader == null
                                            sites[site] = it
                                        })
                                ?.also { claim(site, it, reader) }
                        }
                    }
                ?: return refused()
        var cached: JsonElement? = null
        val changed = locked {
            (entry.invocation != invocation).also {
                if (it) {
                    entry.invocation = invocation
                    cached = cache[invocation]
                    entry.pending = cached == null
                    entry.failed = false
                    // The previous answer stays while the new call is pending.
                    cached?.let { hit -> entry.answer = hit }
                }
            }
        }
        if (changed && cached == null) {
            val call =
                try {
                    start(invocation)
                } catch (e: Throwable) {
                    // Nothing will complete this call: without this the site would stay pending for
                    // good.
                    accept(entry, invocation, null)
                    throw e
                }
            // Answered inside `start`, as a refusal at the call cap is: this read returns it, so no
            // reader
            // needs recomposing, and nothing is written to snapshot state during the composition.
            val answeredInStart = call.isCompleted
            call.invokeOnCompletion { cause ->
                val result = if (cause == null) call.getCompleted() else null
                val answer = (result as? FunctionResult.Value)?.value
                val cancelled = (result as? FunctionResult.Failure)?.code in CANCELLATIONS
                if (accept(entry, invocation, answer, cancelled) && !answeredInStart && !cancelled)
                    Snapshot.global { entry.answers.value++ }
            }
        }
        entry.answers.value // Read for its subscription: the reader recomposes on the next answer.
        return locked { if (entry.pending && !keepPrevious) null else entry.answer }
    }

    /** What a reader of [site] knows about its call; see [statusOf]. */
    enum class Status {
        /** The site waits for an answer, or none was asked for yet. */
        PENDING,

        /** The site holds the answer to its current invocation. */
        ANSWERED,

        /** The call failed, or the table is full and the site was never kept. */
        FAILED,
    }

    /**
     * The state of [site] after a [read]: [Status.FAILED] when the call failed or the site is not
     * kept, [Status.PENDING] while it waits or after a cancellation, else [Status.ANSWERED].
     */
    fun statusOf(site: Any): Status {
        val entry = locked { sites[site] } ?: return Status.FAILED
        return locked {
            when {
                entry.failed -> Status.FAILED
                entry.pending || entry.invocation == null -> Status.PENDING
                else -> Status.ANSWERED
            }
        }
    }

    /** A fresh id for a reader of this table, unique within it. */
    fun newReaderId(): Long = locked { ++nextReaderId }

    /**
     * The answer [site] holds now, or null when it has no site or no answer.
     *
     * [Invariant] Only reads: it creates no site, claims none, starts no call and sends nothing, so
     * a leaving child can show the last answer without calling the agent (RFC-0006 §6.5). The
     * caller recomposes on the next answer of a site that exists.
     */
    fun peek(site: Any): JsonElement? {
        val entry = locked { sites[site] } ?: return null
        entry.answers.value // Read for its subscription, as `read` does.
        return locked { entry.answer }
    }

    /**
     * The result for a site the full table does not take; says so once, since nothing else shows
     * why a binding stays empty.
     */
    private fun refused(): JsonElement? {
        val first = locked {
            refusedSinceFree = true
            !refusalReported.also { refusalReported = true }
        }
        if (first) {
            SduiDiagnostics.report(
                "AnySDUI: a surface keeps at most $maxSites agent-function bindings at a time; further ones have no value while it is full."
            )
        }
        freed.value // Read for its subscription: the reader recomposes, and asks again, once a site
        // is freed.
        return null
    }

    /**
     * Records, under the lock, that [reader] reads the site [entry] kept at [key]. A reader that
     * claims after its [release] is not released again, so that site stays until [clear].
     */
    private fun claim(key: Any, entry: Site, reader: Any?) {
        if (reader != null && entry.readers.add(reader))
            held.getOrPut(reader) { HashSet() }.add(key)
    }

    /**
     * Ends [reader]'s reads: a site no other reader has claimed is freed, unless a read with no
     * reader created it. An answer still in flight for a freed site is dropped.
     */
    fun release(reader: Any) {
        val wake = locked {
            var removed = false
            held.remove(reader)?.forEach { key ->
                val entry = sites[key] ?: return@forEach
                entry.readers.remove(reader)
                if (entry.readers.isEmpty() && !entry.kept) {
                    sites.remove(key)
                    entry.freed = true
                    removed = true
                }
            }
            (removed && refusedSinceFree).also { if (it) refusedSinceFree = false }
        }
        if (wake) Snapshot.global { freed.value++ }
    }

    /** Whether the table takes no further site; read under the lock. */
    private fun isFull() = sites.size >= maxSites

    /**
     * Records [answer] as the result of [invocation], unless the site has moved on to another
     * invocation.
     */
    private fun accept(
        entry: Site,
        invocation: FunctionInvocation,
        answer: JsonElement?,
        cancelled: Boolean = false,
    ): Boolean = locked {
        (entry.invocation == invocation && !entry.freed).also {
            if (it) {
                entry.answer = answer
                entry.pending = false
                entry.failed = answer == null && !cancelled
                if (cancelled) entry.invocation = null
                if (answer != null) remember(invocation, answer)
            }
        }
    }

    /** Keeps a success in the cache when it is small enough; call under the lock. */
    private fun remember(invocation: FunctionInvocation, answer: JsonElement) {
        val size =
            encodedBytes(invocation.args, MAX_CACHED_BYTES) + encodedBytes(answer, MAX_CACHED_BYTES)
        if (size > MAX_CACHED_BYTES) return
        cache.remove(invocation)
        cache[invocation] = answer
        while (cache.size > MAX_CACHED) cache.remove(cache.keys.first())
    }

    /**
     * A counter that a snapshot of any age can read. It is created in a snapshot of its own taken
     * from the global one: a state created in the global snapshot cannot be read by a composition
     * that began earlier.
     */
    private fun newCounter(): MutableState<Int> = Snapshot.global {
        val own = Snapshot.takeMutableSnapshot()
        try {
            own.enter { mutableStateOf(0) }
        } finally {
            own.dispose()
        }
    }

    /** Forgets every site; an answer still in flight reaches no site that is read again. */
    fun clear() = locked {
        sites.values.forEach { it.freed = true }
        sites.clear()
        held.clear()
        cache.clear()
        refusalReported = false
        refusedSinceFree = false
    }
}

/**
 * Holds the reader that claims what is read through the scopes sharing this slot; null claims
 * nothing.
 */
internal class ReaderSlot(var reader: AgentCallReader? = null)

/**
 * One placement's claim on the agent-call bindings it reads: remembered by the placement, it gives
 * them back when the placement leaves the composition or the pass that created it is discarded.
 */
internal class AgentCallReader(private val values: AgentCallValues) : RememberObserver {
    /** Names this reader within its table; part of the key of what it reports. */
    val id: Long = values.newReaderId()

    override fun onRemembered() = Unit

    override fun onForgotten() = values.release(this)

    override fun onAbandoned() = values.release(this)
}
