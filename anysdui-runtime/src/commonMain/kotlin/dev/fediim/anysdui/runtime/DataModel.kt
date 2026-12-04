@file:OptIn(ExperimentalAtomicApi::class)

package dev.fediim.anysdui.runtime

import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.toLong
import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.MAX_JSON_DEPTH
import dev.fediim.anysdui.validation.echoedId
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reactive, tree-structured JSON data model for an SDUI surface backed by a single [JsonObject]
 * root.
 *
 * Implements RFC 6901 JSON Pointer semantics (unescaping `~0` to `~`, `~1` to `/`, handling array
 * index segments, and addressing root with `""` or `"/"`).
 *
 * All mutations perform structural sharing (immutable copy along the path spine down to the updated
 * node), preserving sibling subtrees and eliminating shadowing bugs.
 *
 * [Invariant] Render-path reads go through the internal `read`, which subscribes to one path's
 * invalidation state, and a global [set] or [delete] invalidates only the observed paths on its
 * pointer's spine (CONSTRAINTS.md C4). Writes inside an explicit snapshot, root replacements and
 * [reset] invalidate every render-path reader. [Invariant] On a throttled host
 * ([SurfaceHostLimits.maxRepaintsPerSecond]) the agent's writes are staged and published to [root]
 * together, once a window; every read of [root], [get] and the render path sees the published tree,
 * and every global write of another kind publishes the staged writes first.
 */
public class DataModel(initialRoot: JsonObject = JsonObject(emptyMap())) {

    /**
     * The observable root [JsonObject] representing the surface's entire data model.
     *
     * [Invariant] The published tree: on a throttled host it trails the agent's writes by at most a
     * window. [Anti-Pattern] Reading it (or [get]) in composition subscribes the scope to every
     * write; render reads go through the internal per-path `read`.
     */
    public var root: JsonObject by mutableStateOf(initialRoot, referentialEqualityPolicy())
        private set

    /** Observed by every steady [read]; a bump invalidates every render-path reader. */
    private val wholeTreeEpoch = mutableIntStateOf(0)

    /**
     * Observed by every [read]; only the path registry's probe writes it, from the global snapshot.
     * It is not [wholeTreeEpoch]: an explicit snapshot that bumped that epoch to the same value as
     * a probe would merge without reporting its change.
     */
    private val probeEpoch = mutableIntStateOf(0)

    private val paths = PathRegistry(probe = { Snapshot.global { probeEpoch.intValue++ } })

    /**
     * 1 while a global [set], [delete] or [reset] computes and assigns [root]; serialises them
     * across threads.
     */
    private val writeLock = AtomicInt(0)

    /**
     * The tree the agent's staged writes have built over [root], or null when none are staged.
     * Guarded by [writeLock], like the two below; [root] is never assigned by a staged write.
     */
    private var staged: JsonObject? = null

    /** The root the first staged write was built on; see [staged]. */
    private var stagedBase: JsonObject? = null

    /**
     * The invalidation keys of the staged writes; see [staged]. Never more than [MAX_STAGED_KEYS]:
     * past that [stagedWhole] is set and the keys are dropped.
     */
    private val stagedKeys = mutableSetOf<String>()

    /** Whether a staged write invalidates every reader; see [staged]. */
    private var stagedWhole = false

    /**
     * Incremented by [reset]; [read] drops the path registry when the value it recorded differs.
     */
    @Volatile private var generation = 0

    /** The size of the last tree a ceiling write judged or a write advanced; see [HeldSize]. */
    @Volatile private var heldSize: HeldSize? = null

    /**
     * Resolves a value at [pointer] (RFC 6901 JSON pointer). Returns null if path does not exist or
     * traverses a non-container.
     *
     * [Invariant] Reads [root] directly, so the published tree: safe from any thread, and a read in
     * composition depends on the whole tree. Render-path reads use the internal per-path `read`.
     */
    public operator fun get(pointer: String): JsonElement? {
        val segments = decodePointer(pointer)
        if (segments.isEmpty()) return primitiveRootOf(root) ?: root
        return navigate(root, segments)
    }

    /**
     * [get], but a pointer with a forbidden segment (`__proto__`, `constructor`, `prototype`)
     * throws [IllegalArgumentException] as [set] does.
     *
     * [Invariant] [get] stays total because the render path reads agent-chosen pointers; only a
     * caller that wants a refused read reported uses this.
     */
    internal fun getOrThrow(pointer: String): JsonElement? {
        forbiddenFault(decodePointer(pointer), pointer)?.let { throw IllegalArgumentException(it) }
        return get(pointer)
    }

    /**
     * Writes [value] at [pointer] using structural sharing. A [JsonNull] removes an object member,
     * and is stored in place at an existing list index, so later items keep their indices; past the
     * end of a list it changes nothing. If [pointer] is root (`""` or `"/"`), replaces the entire
     * data model with [value] (or clears it if [value] is [JsonNull]). An index past the end of a
     * list pads the positions between with JSON null.
     *
     * [Invariant] Throws [IllegalArgumentException] and leaves the tree untouched when [trySet]
     * would return a reason. An agent or a component chooses the pointer, so code on those paths
     * calls [trySet] instead. [Invariant] Safe from any thread. Outside an explicit snapshot,
     * global writes are serialised by an internal spin lock, so concurrent global writers never
     * lose or revert each other's writes; a writer on the UI thread may spin briefly while another
     * thread assigns [root]. The write then invalidates the observed paths on its spine, widened to
     * the array it pads past or to the shallowest container it creates, or every reader for a root
     * replacement. [Invariant] Inside an explicit snapshot (including observer snapshots and
     * composition), the write lands in that snapshot and invalidates every render-path reader when
     * it applies. A structurally equal write changes nothing and invalidates nothing.
     * [Anti-Pattern] Do not write to a [DataModel] from a snapshot write or apply observer that
     * runs during another write to it: the lock is not reentrant. [Invariant] On a throttled host a
     * global write publishes the agent's staged writes first, in the same lock section, so the
     * write lands over them. [Anti-Pattern] Do not write inside an explicit snapshot on a throttled
     * host and expect it to survive: a publication pending at that moment may replace it.
     * [Anti-Pattern] On a throttled host an observer of [root] (a snapshot write or apply observer)
     * runs inside the surface's stage lock and this model's write lock when a publication assigns
     * [root]: it must not write to this model or apply a message to its surface.
     */
    public operator fun set(pointer: String, value: JsonElement) {
        trySet(pointer, value)?.let { throw IllegalArgumentException(it) }
    }

    /**
     * [set] that reports a refused write instead of throwing: null when the write was made (or
     * changed nothing), else the reason, with the tree untouched and nothing invalidated.
     *
     * Refused, checked against the tree the write would change: a pointer with a segment named
     * `__proto__`, `constructor` or `prototype` ("Forbidden path segment …"), a pointer that
     * continues through a string, number or boolean ("Cannot set path …"), the root included when a
     * write to a root that is no object wrapped it, and a segment under an existing list that is
     * not a canonical index — digits only, no leading zero, no sign ("non-numeric segment …") — or
     * is an index too large to address; a pointer of more than 50 segments, for any value, and a
     * value that nests objects and lists deeper than the pointer leaves of those 50 levels, both
     * before the lock is taken and the pointer followed; and a write that would add more than 100
     * 000 list items, counted over every list it pads or creates on its path, before anything is
     * allocated, or that would create a list item above index 10 000. An item that exists is
     * written at any index. A missing key, an index past the end and an explicit `null` on the way
     * are not refused within those bounds: the write creates the containers it needs. A JSON null
     * value never pads, so it is not counted. [Invariant] After a write that was not refused, no
     * value lies under more than 50 objects and lists, provided none did before: one of the 50
     * levels is kept for the object a root value that is no object is wrapped in, and for the item
     * a final index may pad, though padding is JSON null and nests nothing. That last rule is
     * conservative since padding became null: at exactly 50 segments a non-null value is refused
     * only where the final segment pads, that is under an existing list at an index above its size,
     * and under a list the write creates (the path left the tree above, or the last level is a JSON
     * null) at any segment that parses as a number above 0; the check runs in [writeFault], under
     * the lock. Under an existing object a numeric segment is a key and pads nothing. [reset] and
     * the constructor take any tree. [Invariant] A refused write does not assign the held tree, so
     * nothing compares it. [Invariant] The reason quotes the pointer and a segment cut to 64
     * characters, with control characters and line separators replaced, so an agent-chosen pointer
     * cannot forge a log line.
     */
    public fun trySet(pointer: String, value: JsonElement): String? =
        trySet(pointer, value, maxEncodedBytes = null)

    /**
     * [trySet] with a ceiling on the tree's size as compact JSON in UTF-8 bytes ([encodedBytes]);
     * null is no ceiling.
     *
     * [Invariant] A write whose result is over [maxEncodedBytes] is refused with a reason and
     * changes nothing, unless the result is smaller than the tree it replaces: a tree already over
     * the ceiling can be shrunk, never grown. [Invariant] The size is counted inside the write,
     * never encoded: the held tree's size is kept across writes and recounted once when it is not
     * known; a path write counts only the replaced and the written subtree (at most one message's
     * value and 100 000 padding items), exactly; a root replacement counts the candidate and stops
     * at the first byte past the limit. A write without a ceiling advances a known held size by the
     * same delta. The reason does not state the size, since the count can stop early.
     *
     * [Invariant] With [stage], outside an explicit snapshot, the write is computed and judged
     * against the staged tree (the published one when none is staged) and kept staged: [root] and
     * the readers are untouched until [publishStaged]. Inside an explicit snapshot [stage] is
     * ignored and the write lands there as [set] does.
     */
    internal fun trySet(
        pointer: String,
        value: JsonElement,
        maxEncodedBytes: Int?,
        stage: Boolean = false,
    ): String? {
        // The pointer's depth, the value's depth and the decoding run before the write lock is
        // taken: they read only the arguments. The padding rule needs the held tree, so
        // [writeFault] applies it under the lock.
        val segments =
            decodeWithinDepth(pointer)
                ?: return "Cannot set path '${echoedId(pointer)}': it has more than $MAX_TREE_DEPTH segments"
        forbiddenFault(segments, pointer)?.let {
            return it
        }
        // One level is kept for the object a root value that is no object is wrapped in.
        val wrapsRoot = segments.isEmpty() && value !is JsonObject && value !is JsonNull
        val left = MAX_TREE_DEPTH - segments.size - (if (wrapsRoot) 1 else 0)
        if (nestsDeeperThan(value, left)) return tooDeepFault(pointer)
        var fault: String? = null
        write(stage) { old ->
            val result = computeSet(old, segments, pointer, value) { fault = it }
            if (result.newRoot === old) return@write result
            val held = heldSize
            val hit = held?.takeIf { it.tree === old }
            if (maxEncodedBytes == null) {
                if (segments.isEmpty()) heldSize = null
                else if (hit != null) {
                    val delta = encodedSizeDelta(old, result.newRoot, segments)
                    heldSize = HeldSize(result.newRoot, hit.bytes + delta)
                }
                return@write result
            }
            val max = maxEncodedBytes.toLong()
            // Counted, never encoded: the held size is kept, a miss recounts the held tree once,
            // and a root replacement counts the candidate (message-sized) and stops at the limit.
            var heldBytes = hit?.bytes
            fun heldNow(): Long =
                heldBytes
                    ?: encodedBytes(old, stopAbove = max)
                        .let { if (it <= max) it else encodedBytes(old) }
                        .also { heldBytes = it }
            val candidate =
                if (segments.isEmpty()) encodedBytes(result.newRoot, stopAbove = max)
                else heldNow() + encodedSizeDelta(old, result.newRoot, segments)
            if (candidate <= max) {
                heldSize = HeldSize(result.newRoot, candidate)
                return@write result
            }
            // The held tree is already over the ceiling: accept the candidate only if it is
            // smaller.
            val over = heldNow()
            if (over > max) {
                val exact =
                    if (segments.isEmpty()) encodedBytes(result.newRoot, stopAbove = over - 1)
                    else candidate
                if (exact < over) {
                    heldSize = HeldSize(result.newRoot, exact)
                    return@write result
                }
            }
            heldSize = HeldSize(old, over)
            fault = "data model would be more than $maxEncodedBytes bytes"
            WriteResult(old, null)
        }
        return fault
    }

    private inline fun computeSet(
        old: JsonObject,
        segments: List<String>,
        pointer: String,
        value: JsonElement,
        onFault: (String) -> Unit,
    ): WriteResult {
        if (segments.isEmpty()) {
            val replacement =
                when (value) {
                    is JsonNull -> JsonObject(emptyMap())
                    is JsonObject -> value
                    else -> JsonObject(mapOf("" to value))
                }
            return WriteResult(if (replacement == old) old else replacement, null)
        }
        val fault = writeFault(old, segments, pointer, grows = value !is JsonNull)
        if (fault != null) onFault(fault)
        return when {
            fault != null -> WriteResult(old, null)
            value !is JsonNull && navigate(old, segments) == value -> WriteResult(old, null)
            value !is JsonNull ->
                WriteResult(
                    setInElement(old, segments, value) as? JsonObject ?: JsonObject(emptyMap()),
                    setInvalidationRoot(old, segments),
                )
            navigate(old, segments.dropLast(1)) is JsonArray -> {
                // A null keeps its slot in a list; where there is no slot there is nothing to null.
                if (navigate(old, segments) == null) WriteResult(old, null)
                else
                    WriteResult(
                        setInElement(old, segments, value) as JsonObject,
                        setInvalidationRoot(old, segments),
                    )
            }
            else ->
                WriteResult(
                    deleteInElement(old, segments) as? JsonObject ?: JsonObject(emptyMap()),
                    deleteInvalidationRoot(old, segments),
                )
        }
    }

    /**
     * Deletes the value at [pointer]: an object member is removed, and a list item is removed with
     * the later items shifting down (unlike a null written with [set], which keeps the slot). If
     * [pointer] is root (`""` or `"/"`), clears the data model to an empty object. A pointer that
     * leads nowhere changes nothing and is never refused; nor does a pointer of more than 50
     * segments, which is not followed at all.
     *
     * [Invariant] Same threading and invalidation contract as [set]; deleting an array element
     * invalidates readers of the whole array, because later indices shift.
     */
    public fun delete(pointer: String) {
        val segments = decodeWithinDepth(pointer) ?: return
        write { old ->
            if (segments.isEmpty()) {
                WriteResult(if (old.isEmpty()) old else JsonObject(emptyMap()), null)
            } else {
                WriteResult(
                    deleteInElement(old, segments) as? JsonObject ?: JsonObject(emptyMap()),
                    deleteInvalidationRoot(old, segments),
                )
            }
        }
    }

    /**
     * Resets the data model with a new [JsonObject] root.
     *
     * [Invariant] Safe from any thread, serialised with [set] and [delete]. It writes [root], then
     * advances a generation that makes the internal `read` drop its registry, then invalidates
     * every render-path reader, in that order. [Invariant] Inside an explicit snapshot it only
     * replaces [root] and invalidates every render-path reader when that snapshot applies; the
     * registry is kept, so a snapshot that is discarded or fails to apply changes nothing.
     */
    public fun reset(newRoot: JsonObject = JsonObject(emptyMap())) {
        if (Snapshot.isInSnapshot) {
            val before = root
            root = if (newRoot == before) before else newRoot
            if (root !== before) wholeTreeEpoch.intValue++
            return
        }
        withWriteLock {
            publishStagedLocked()
            root = if (newRoot == root) root else newRoot
            generation++
            wholeTreeEpoch.intValue++
        }
    }

    /**
     * Returns a new Compose [State] observing the value at [pointer], compared structurally.
     *
     * [Invariant] Each call creates a new derived state that recomputes on every write to [root].
     * It is not the render path's isolation mechanism; that is the internal per-path `read`.
     */
    public fun derived(pointer: String): State<JsonElement?> {
        return derivedStateOf { get(pointer) }
    }

    /**
     * Reads the value at [pointer] for rendering: the calling scope recomposes only when a write
     * may have changed this path.
     *
     * [Invariant] Must run in composition or in a UI event handler on the composing thread; the
     * path registry is confined to that thread, like `SurfaceState.interactionSources`. No
     * non-transparent nested snapshot may be entered on that thread during a composition pass
     * (transparent observer snapshots report their parent's id and are fine). [Invariant] Paths are
     * keyed canonically; see [PathRegistry] for aliasing, publication and settling. Until a path
     * was published to writers before the current snapshot began, or while it is aliased, the read
     * also depends on [root], through [PathRegistry.Entry.unsettledValue]; afterwards it depends
     * only on its own invalidation state and the whole-tree epoch.
     *
     * Why no reader is left stale: (P1) a committed global write is visible to every snapshot
     * created later. (P2) a path is published on the composing thread, from a later snapshot than
     * the one that created its state (so after that snapshot applied), and before any snapshot that
     * treats it as steady. A global writer holds the write lock and reads the published registry
     * only after assigning [root]: if it sees the path it bumps it; if not, it committed before
     * publication, so before any steady reader's snapshot began, and that reader saw the write
     * (P1). Unpublished and aliased paths depend on [root] through a derived state.
     * Explicit-snapshot writes, root replacements and [reset] bump the whole-tree epoch, which
     * every steady read observes; a steady read that saw the old generation precedes reset's epoch
     * bump. Global writers are serialised, so none reverts another's path; if an explicit snapshot
     * applies during a locked write, the writer bumps the epoch again. A staged span is a locked
     * write that lasts from the first staged write to its publication: the tree it built is
     * assigned to [root] then, which reverts a path an explicit snapshot wrote and applied
     * meanwhile, so the publication bumps the epoch when [root] is no longer the tree the span
     * began on. Lost increments still change the value a reader recorded.
     *
     * Tracked paths are bounded (see [PathRegistry]): a refused or reaped path depends on [root]
     * until it is tracked and published again. (P3) A reaped entry was last returned by `entryFor`
     * before the probe that set the current round, and that read observed the probe epoch just
     * before (this method reads both epochs, then calls `entryFor`), in a snapshot that existed
     * before the probe. The probe's global write to the probe epoch therefore invalidates every
     * reader still observing the entry. No explicit snapshot writes the probe epoch, so none can
     * merge with a probe and hide its own whole-tree epoch bump, which reaches readers as before.
     * The reader's next read registers a new unpublished entry in a snapshot created after the
     * probe, so it observes [root]: a global write that committed before that snapshot is visible
     * to it (P1), a later one changes [root]. A writer that still sees the old published map bumps
     * the reaped entry, which is harmless. None of this depends on when the reap runs.
     */
    internal fun read(pointer: String): JsonElement? {
        if (pointer.isEmpty() || pointer == "/") return root
        val now = Snapshot.current.snapshotId.toLong()
        wholeTreeEpoch.intValue
        probeEpoch.intValue
        val entry =
            paths.entryFor(pointer, now, generation)
                ?: return navigate(root, decodePointer(pointer))
        entry.version.intValue
        return if (!entry.aliased && entry.publishedAt in 0 until now) {
            Snapshot.withoutReadObservation { navigate(root, entry.segments) }
        } else {
            entry.unsettledValue { navigate(root, entry.segments) }
        }
    }

    /** Number of paths [read] tracks; 0 while a [reset] is pending. Test hook. */
    internal val trackedPathCount: Int
        get() = paths.trackedCount(generation)

    /** Number of probes the path registry has run. Test hook. */
    internal val registryProbeCount: Int
        get() = paths.probeCount

    /** The path registry's monotonic clock in milliseconds; tests step it. Test hook. */
    internal var registryClock: () -> Long
        get() = paths.clockMillis
        set(value) {
            paths.clockMillis = value
        }

    /**
     * A computed write: the new tree, and the canonical key whose spine it invalidates (null: every
     * reader).
     */
    private class WriteResult(val newRoot: JsonObject, val invalidationRoot: String?)

    private inline fun write(stage: Boolean = false, compute: (JsonObject) -> WriteResult) {
        if (Snapshot.isInSnapshot) {
            val before = root
            // The same tree is not assigned: the state would compare it with itself, level by
            // level.
            compute(before).newRoot.let { if (it !== before) root = it }
            if (root !== before) wholeTreeEpoch.intValue++
            return
        }
        withWriteLock {
            if (stage) {
                val base = staged ?: root
                val result = compute(base)
                if (result.newRoot !== base) {
                    if (staged == null) stagedBase = root
                    staged = result.newRoot
                    val key = result.invalidationRoot
                    if (key == null) {
                        stagedWhole = true
                    } else if (!stagedWhole) {
                        stagedKeys.add(key)
                        // Bounded memory and publish work: many keys cost as much as all readers.
                        if (stagedKeys.size > MAX_STAGED_KEYS) {
                            stagedWhole = true
                            stagedKeys.clear()
                        }
                    }
                }
                return@withWriteLock
            }
            publishStagedLocked()
            val epochBefore = wholeTreeEpoch.intValue
            val before = root
            val result = compute(before)
            if (result.newRoot !== before) root = result.newRoot
            // An explicit snapshot applied during this section, and this write may have replaced
            // its change.
            val snapshotAppliedMeanwhile = wholeTreeEpoch.intValue != epochBefore
            if (root !== before) {
                val invalidationRoot = result.invalidationRoot
                if (invalidationRoot == null) wholeTreeEpoch.intValue++
                else paths.invalidate(invalidationRoot)
            }
            if (snapshotAppliedMeanwhile) wholeTreeEpoch.intValue++
        }
    }

    /**
     * Publishes the staged writes: assigns [root], then invalidates the staged keys (or every
     * reader), then the snapshot-meanwhile bump, the sequence of [write]. Returns whether [root]
     * changed.
     */
    internal fun publishStaged(): Boolean {
        var changed = false
        withWriteLock { changed = publishStagedLocked() }
        return changed
    }

    /** [publishStaged] for a caller that holds [writeLock]. */
    private fun publishStagedLocked(): Boolean {
        val pending = staged ?: return false
        val whole = stagedWhole
        val keys = stagedKeys.toList()
        val base = stagedBase
        staged = null
        stagedBase = null
        stagedWhole = false
        stagedKeys.clear()
        val epochBefore = wholeTreeEpoch.intValue
        val before = root
        // An explicit snapshot wrote [root] since the span began: the pending tree reverts that.
        val rootMovedMeanwhile = before !== base
        if (pending !== before) root = pending
        // An explicit snapshot applied during this section, and the publication may have replaced
        // its change.
        val snapshotAppliedMeanwhile = wholeTreeEpoch.intValue != epochBefore
        val changed = root !== before
        if (changed) {
            if (whole) wholeTreeEpoch.intValue++ else keys.forEach { paths.invalidate(it) }
        }
        if (snapshotAppliedMeanwhile || rootMovedMeanwhile) wholeTreeEpoch.intValue++
        return changed
    }

    /**
     * Runs [block] while holding [writeLock]. The section only computes and assigns a tree and
     * bumps invalidation state, so contention is a short spin; single-threaded targets never
     * contend.
     */
    private inline fun withWriteLock(block: () -> Unit) {
        while (!writeLock.compareAndSet(0, 1)) {
            // Spin: another thread is assigning root.
        }
        try {
            block()
        } finally {
            writeLock.store(0)
        }
    }

    public companion object {
        /**
         * Decodes an RFC 6901 JSON Pointer path into individual unescaped segments.
         *
         * [Invariant] Empty segments are dropped, so `/foo/`, `//foo` and `/foo//` are `/foo`;
         * `""`, `/` and `//` are the root. A key `""` cannot be addressed.
         */
        public fun decodePointer(pointer: String): List<String> =
            pointer
                .split('/')
                .filter { it.isNotEmpty() }
                .map { segment ->
                    segment.replace("~1", "/").replace("~0", "~")
                }

        /** Path segments no pointer may name, as upstream refuses them on read and write. */
        private val FORBIDDEN_SEGMENTS = setOf("__proto__", "constructor", "prototype")

        /** The refusal of a pointer that names a segment of [FORBIDDEN_SEGMENTS], else null. */
        private fun forbiddenFault(segments: List<String>, pointer: String): String? {
            val segment = segments.firstOrNull { it in FORBIDDEN_SEGMENTS } ?: return null
            return "Forbidden path segment '${echoedId(segment)}' in '${echoedId(pointer)}'"
        }

        /**
         * The primitive a write to the root wrapped in [root] as `{"": value}`, else null.
         * [Invariant] No pointer reaches a key `""` ([decodePointer]), so such a root holds a
         * primitive, and a write below it is refused.
         */
        private fun primitiveRootOf(root: JsonObject): JsonElement? =
            (root[""] as? JsonPrimitive)?.takeIf { root.size == 1 && it !is JsonNull }

        /** The list index [segment] spells: digits only, no leading zero, no sign; else null. */
        private fun indexOf(segment: String): Int? =
            if (CANONICAL_INDEX.matches(segment)) segment.toIntOrNull() else null

        /**
         * The most levels of objects and lists a write may leave between the root and any value:
         * the segments of its pointer plus the levels the written value nests, so also the most
         * segments the pointer of a write or a delete may have. The write and the delete recurse
         * once per segment, and what later walks the tree (`toString`, `equals`) recurses once per
         * level; the bound is upstream's global recursion limit at the pin, 50, under the frame cap
         * [MAX_JSON_DEPTH].
         *
         * Measured, not derived (JBR 21, arm64, a thread asked for 256 KB; the first depth, in
         * steps of 8, at which a chain of objects overflowed): `toString` 136 on a cold call,
         * `equals` 2 536, a write, read and delete through the chain 2 520. The stack size is a
         * hint to the JVM, so the figures move between runs.
         */
        internal const val MAX_TREE_DEPTH = 50

        /**
         * [decodePointer], or null when [pointer] has more than [MAX_TREE_DEPTH] segments. A
         * pointer with more slashes than any pointer within the bound is refused before it is
         * split.
         */
        private fun decodeWithinDepth(pointer: String): List<String>? {
            if (pointer.count { it == '/' } > MAX_TREE_DEPTH + 1) return null
            return decodePointer(pointer).takeIf { it.size <= MAX_TREE_DEPTH }
        }

        /**
         * Whether [value] nests objects and lists more than [levels] deep. Walks level by level,
         * never recursing. Also bounds a `createSurface` data model before it is installed.
         */
        internal fun nestsDeeperThan(value: JsonElement, levels: Int): Boolean {
            var level = listOf(value)
            var depth = 0
            while (true) {
                val containers = level.filter { it is JsonObject || it is JsonArray }
                if (containers.isEmpty()) return false
                if (++depth > levels) return true
                level = containers.flatMap { if (it is JsonObject) it.values else it as JsonArray }
            }
        }

        /** The most distinct keys staged writes track; more invalidate every reader. */
        internal const val MAX_STAGED_KEYS = 64

        /** The most list items one write may add, over all the lists on its path. */
        internal const val MAX_LIST_GROWTH = 100_000

        /**
         * The highest index a write may create in a list, upstream's limit at the pin. An item that
         * already exists is written at any index.
         */
        internal const val MAX_LIST_INDEX = 10_000

        private fun indexTooHighFault(pointer: String): String =
            "Cannot set path '${echoedId(pointer)}': a list index above $MAX_LIST_INDEX"

        /** The words of [tooDeepFault] that tell a recursion-limit refusal from another one. */
        internal const val RECURSION_LIMIT_PHRASE = "Global recursion limit exceeded"

        /**
         * The refusal of a write that would leave a value under more than [MAX_TREE_DEPTH] levels.
         */
        private fun tooDeepFault(pointer: String): String =
            "Cannot set path '${echoedId(pointer)}': $RECURSION_LIMIT_PHRASE, the value " +
                "would nest the data model deeper than $MAX_TREE_DEPTH levels"

        /**
         * Why a write at [segments] must be refused given the tree [old], or null; [trySet] states
         * the rules. [grows] is false for a JSON null, which never pads a list, so its list growth
         * is not counted and it never pads at the last level.
         *
         * [Invariant] At exactly [MAX_TREE_DEPTH] segments a write is refused where [setInElement]
         * would pad at the final segment, with the list-growth fault checked first. It pads under
         * an existing list at an index above its size, and under a list it creates (the path left
         * the tree above, or the last level is a JSON null) wherever the final segment parses as a
         * number above 0, so `05` and `+5` too. It never pads under an existing object.
         */
        private fun writeFault(
            old: JsonObject,
            segments: List<String>,
            pointer: String,
            grows: Boolean,
        ): String? {
            if (primitiveRootOf(old) != null) {
                return "Cannot set path '${echoedId(pointer)}': '' is not an object or list"
            }
            val atTheBound = grows && segments.size == MAX_TREE_DEPTH
            val finalPads = atTheBound && (segments.last().toIntOrNull() ?: 0) > 0
            // List items [setInElement] would add from [from] on, where the path has left the tree:
            // there every segment it reads as an index pads a new list up to it. A segment counts
            // when toIntOrNull reads one, a superset of [indexOf]'s, so the sum is never too low.
            // A Long, so far indices cannot wrap the sum. [padsLastLevel] is whether the write then
            // pads at the last level.
            fun leavesTheTree(from: Int, alreadyAdded: Long, padsLastLevel: Boolean): String? {
                if (grows) {
                    var added = alreadyAdded
                    for (i in from until segments.size) {
                        val index = segments[i].toIntOrNull() ?: continue
                        if (index > MAX_LIST_INDEX) return indexTooHighFault(pointer)
                        if (index >= 0) added += index + 1L
                    }
                    if (added > MAX_LIST_GROWTH) {
                        return "Cannot set path '${echoedId(pointer)}': the write would add more than $MAX_LIST_GROWTH list items"
                    }
                }
                return if (padsLastLevel) tooDeepFault(pointer) else null
            }
            var current: JsonElement = old
            for ((depth, segment) in segments.withIndex()) {
                current =
                    when (current) {
                        is JsonObject ->
                            current[segment]
                                ?: return leavesTheTree(
                                    depth + 1,
                                    0,
                                    finalPads && depth < segments.lastIndex,
                                )
                        is JsonArray -> {
                            if (!CANONICAL_INDEX.matches(segment)) {
                                return "non-numeric segment '${echoedId(segment)}' in '${echoedId(pointer)}': " +
                                    "a list index is digits with no leading zero"
                            }
                            val index =
                                segment.toIntOrNull()
                                    ?: return "Cannot set path '${echoedId(pointer)}': index '${echoedId(segment)}' is too large for a list"
                            if (grows && index > MAX_LIST_INDEX && index >= current.size) {
                                return indexTooHighFault(pointer)
                            }
                            current.getOrNull(index)
                                ?: return leavesTheTree(
                                    depth + 1,
                                    index - current.size + 1L,
                                    if (depth < segments.lastIndex) finalPads
                                    else atTheBound && index > current.size,
                                )
                        }
                        is JsonNull -> return leavesTheTree(depth, 0, finalPads)
                        else -> {
                            val prefix =
                                segments.take(depth).joinToString("") { "/" + encodeSegment(it) }
                            return "Cannot set path '${echoedId(pointer)}': '${echoedId(prefix)}' is not an object or list"
                        }
                    }
            }
            return null
        }

        /** Encodes a single path segment for RFC 6901 JSON Pointer compliance. */
        public fun encodeSegment(segment: String): String {
            return segment.replace("~", "~0").replace("/", "~1")
        }

        /**
         * The value at [pointer] in the immutable tree [root], or null when the path does not exist
         * or traverses a non-container; the root itself for `""` and `/`.
         *
         * [Invariant] Reads nothing from a live model, so it subscribes no composition: a leaving
         * child reads a frozen root through it (RFC-0006 §6.5). The pointer is decoded as
         * [decodePointer] does; the depth and length bounds of a render read are the caller's.
         */
        internal fun readFrozen(root: JsonElement, pointer: String): JsonElement? =
            navigate(root, decodePointer(pointer))

        private fun navigate(element: JsonElement, segments: List<String>): JsonElement? {
            var current: JsonElement = element
            for (segment in segments) {
                when (current) {
                    is JsonObject -> {
                        current = current[segment] ?: return null
                    }
                    is JsonArray -> {
                        val index = indexOf(segment) ?: return null
                        if (index in 0 until current.size) {
                            current = current[index]
                        } else {
                            return null
                        }
                    }
                    else -> return null
                }
            }
            return current
        }

        private fun setInElement(
            element: JsonElement,
            segments: List<String>,
            value: JsonElement,
        ): JsonElement {
            if (segments.isEmpty()) return value
            val head = segments.first()
            val tail = segments.drop(1)

            return when (element) {
                is JsonObject -> {
                    val existingChild = element[head]
                    val child =
                        existingChild
                            ?: if (tail.firstOrNull()?.let(::indexOf) != null) {
                                JsonArray(emptyList())
                            } else {
                                JsonObject(emptyMap())
                            }
                    val updatedChild = setInElement(child, tail, value)
                    if (updatedChild === existingChild) return element
                    val mutableMap = element.toMutableMap()
                    mutableMap[head] = updatedChild
                    JsonObject(mutableMap)
                }
                is JsonArray -> {
                    val index = indexOf(head) ?: return element
                    element.withItem(index) { setInElement(it, tail, value) }
                }
                else -> {
                    val child =
                        if (tail.firstOrNull()?.let(::indexOf) != null) {
                            JsonArray(emptyList())
                        } else {
                            JsonObject(emptyMap())
                        }
                    val updatedChild = setInElement(child, tail, value)
                    val index = indexOf(head)
                    if (index != null) {
                        val list = mutableListOf<JsonElement>()
                        while (list.size <= index) list.add(JsonNull)
                        list[index] = updatedChild
                        JsonArray(list)
                    } else {
                        JsonObject(mapOf(head to updatedChild))
                    }
                }
            }
        }

        private fun deleteInElement(element: JsonElement, segments: List<String>): JsonElement {
            if (segments.isEmpty()) return JsonObject(emptyMap())
            val head = segments.first()
            val tail = segments.drop(1)

            return when (element) {
                is JsonObject -> {
                    if (!element.containsKey(head)) return element
                    if (tail.isEmpty()) {
                        JsonObject(element.filterKeys { it != head })
                    } else {
                        val child = element.getValue(head)
                        val updatedChild = deleteInElement(child, tail)
                        if (updatedChild === child) return element
                        val mutableMap = element.toMutableMap()
                        mutableMap[head] = updatedChild
                        JsonObject(mutableMap)
                    }
                }
                is JsonArray -> {
                    val index = indexOf(head) ?: return element
                    if (index !in 0 until element.size) return element
                    if (tail.isEmpty()) {
                        JsonArray(element.filterIndexed { i, _ -> i != index })
                    } else {
                        element.withItem(index) { deleteInElement(it, tail) }
                    }
                }
                else -> element
            }
        }
    }
}

/**
 * The size of [element] as compact JSON in UTF-8 bytes, the unit of
 * [SurfaceHostLimits.maxDataModelBytes], counted without building the text: exactly the length of
 * `element.toString().encodeToByteArray()` (kotlinx-serialization-json 1.11.0), except a lone
 * surrogate, which counts 3 bytes (U+FFFD) on every target.
 *
 * Returns the exact size when it is at most [stopAbove], else some value above [stopAbove] and at
 * most the exact size: the count stops at the first byte past the limit and reads no more of the
 * tree. [Invariant] Iterative, with memory proportional to the depth, so a tree too deep to print
 * is counted without overflowing the stack.
 */
@AnysduiInternalApi
public fun encodedBytes(element: JsonElement, stopAbove: Long = Long.MAX_VALUE): Long {
    var total = 0L
    val open = ArrayList<CountingFrame>()
    var pending: JsonElement? = element
    while (true) {
        val value = pending
        if (value != null) {
            pending = null
            when (value) {
                is JsonObject -> {
                    total += 1
                    open.add(CountingFrame(value.entries.iterator(), null))
                }
                is JsonArray -> {
                    total += 1
                    open.add(CountingFrame(null, value.iterator()))
                }
                is JsonPrimitive ->
                    total += utf8Bytes(value.content, value.isString, budget = stopAbove - total)
            }
            if (total > stopAbove) return total
        }
        val frame = open.lastOrNull() ?: return total
        if (!frame.hasNext()) {
            total += 1
            open.removeAt(open.lastIndex)
        } else {
            if (frame.started) total += 1
            frame.started = true
            if (total > stopAbove) return total
            pending = frame.next()
            frame.key?.let { total += utf8Bytes(it, quoted = true, budget = stopAbove - total) + 1 }
        }
        if (total > stopAbove) return total
    }
}

/** An open object or list of [encodedBytes]: the children not yet counted. */
private class CountingFrame(
    private val entries: Iterator<Map.Entry<String, JsonElement>>?,
    private val items: Iterator<JsonElement>?,
) {
    /** Whether a child was counted already, so the next one is preceded by a comma. */
    var started = false

    /** The key of the member [next] returned last; null in a list. */
    var key: String? = null

    fun hasNext(): Boolean = entries?.hasNext() ?: items!!.hasNext()

    fun next(): JsonElement {
        if (entries == null) return items!!.next()
        val entry = entries.next()
        key = entry.key
        return entry.value
    }
}
