package dev.fediim.anysdui.runtime

import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import kotlin.concurrent.Volatile
import kotlin.time.TimeSource
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * The observed-path registry behind [DataModel.read]: which paths render-path readers depend on,
 * and the invalidation state a writer bumps for each.
 *
 * [Invariant] [entryFor] and [trackedCount] run on the composing thread only. Writers on any thread
 * call [invalidate], which only reads the published maps: immutable, replaced whole, written by the
 * composing thread alone, so publication stays on the composing thread. [Invariant] A path is
 * published to writers by the first [entryFor] call in a later snapshot than the one that created
 * its entry, all ready entries in one copy, so writers never see invalidation state created in a
 * snapshot that has not applied. [Invariant] Tracked paths never exceed a limit that starts at
 * [TRACKED_PATH_BOUND]. Entries are dropped only when the generation passed to [entryFor] changes,
 * or by the round rule: a probe advances the round and calls the `probe` callback, which
 * invalidates every reader that read before it; a later reap drops the entries no [entryFor] call
 * stamped since that probe. A full registry refuses new paths until a reap is allowed (the last
 * probe ran in an earlier snapshot, at least [REAP_GRACE_MS] ago), and doubles its limit when the
 * registry is still full after a reap.
 *
 * [probe] must invalidate every render-path reader that read before the call. It runs on the
 * composing thread.
 */
internal class PathRegistry(private val probe: () -> Unit) {

    /**
     * One observed path: its canonical key, decoded segments and the invalidation state readers
     * observe.
     */
    class Entry(
        val key: String,
        val segments: List<String>,
        /**
         * A segment parses as an index but is not canonical (`01`, `+1`); readers depend on the
         * whole tree.
         */
        val aliased: Boolean,
        /** Snapshot id [version] was created in. */
        val createdIn: Long,
    ) {
        val version = mutableIntStateOf(0)

        /** The round current when [entryFor] last returned this entry. Composing thread only. */
        var lastRound = 0

        /** Snapshot id at publication to writers, or -1. Composing thread only. */
        var publishedAt = -1L

        // Created on the first unsettled read; dropped with the entry when it is reaped.
        private var unsettled: State<JsonElement?>? = null

        /**
         * The path's value from [compute] (a navigation of the data root), read while the path is
         * unpublished or aliased: the reader depends on this value, not on every write to the tree.
         * Composing thread only.
         */
        fun unsettledValue(compute: () -> JsonElement?): JsonElement? =
            (unsettled ?: derivedStateOf(compute).also { unsettled = it }).value
    }

    // Composing thread only.
    private val byRaw = HashMap<String, Entry>()
    private val byKey = HashMap<String, Entry>()
    private val pending = ArrayList<Entry>()
    private var localGeneration = 0
    private var round = 0
    private var limit = TRACKED_PATH_BOUND
    private var registeredSinceProbe = 0
    private var probedIn = -1L
    private var probedAt = 0L
    private val startMark = TimeSource.Monotonic.markNow()

    /** Probes so far. Test hook. */
    internal var probeCount = 0
        private set

    /** Monotonic milliseconds; tests replace it to step time. */
    internal var clockMillis: () -> Long = { startMark.elapsedNow().inWholeMilliseconds }

    @Volatile private var published: Map<String, Entry> = emptyMap()

    @Volatile private var publishedInterior: Set<String> = emptySet()

    /**
     * Returns the entry for [pointer] as read in snapshot [now], registering it on first use, or
     * null when the registry is full and may not reap yet: the caller then depends on the root.
     * Drops every entry and resets the limit first when [generation] differs from the one last
     * seen, and publishes pending entries that were created in an earlier snapshot.
     */
    fun entryFor(pointer: String, now: Long, generation: Int): Entry? {
        if (localGeneration != generation) {
            byRaw.clear()
            byKey.clear()
            pending.clear()
            published = emptyMap()
            publishedInterior = emptySet()
            limit = TRACKED_PATH_BOUND
            registeredSinceProbe = 0
            localGeneration = generation
        }
        if (pending.isNotEmpty() && pending[0].createdIn != now) publishPending(now)
        val hit = byRaw[pointer]
        if (hit != null) {
            hit.lastRound = round
            return hit
        }
        return register(pointer, now)
    }

    /** Number of tracked paths; 0 when [generation] differs from the one last seen. */
    fun trackedCount(generation: Int): Int = if (localGeneration != generation) 0 else byKey.size

    /**
     * Bumps every published path that a write under [invalidationRoot] may have changed: the root
     * itself, its ancestors, and, when it is an observed interior path, everything below it (an
     * O(published) scan).
     */
    fun invalidate(invalidationRoot: String) {
        val entries = published
        if (entries.isEmpty()) return
        var slash = invalidationRoot.indexOf('/', 1)
        while (slash > 0) {
            entries[invalidationRoot.substring(0, slash)]?.let { it.version.intValue++ }
            slash = invalidationRoot.indexOf('/', slash + 1)
        }
        entries[invalidationRoot]?.let { it.version.intValue++ }
        if (invalidationRoot in publishedInterior) {
            val prefix = "$invalidationRoot/"
            for ((key, entry) in entries) if (key.startsWith(prefix)) entry.version.intValue++
        }
    }

    private fun register(pointer: String, now: Long): Entry? {
        val segments = DataModel.decodePointer(pointer)
        val key = buildString {
            segments.forEach { append('/').append(DataModel.encodeSegment(it)) }
        }
        val known = byKey[key]
        if (known != null) {
            known.lastRound = round
            byRaw[pointer] = known
            return known
        }
        if (byKey.size >= limit && !makeRoom(now)) return null
        val entry = Entry(key, segments, segments.any { isAliasedIndex(it) }, createdIn = now)
        entry.lastRound = round
        byKey[key] = entry
        byRaw[pointer] = entry
        pending += entry
        if (++registeredSinceProbe >= limit / 2) probeNow(now)
        return entry
    }

    /** Advances the round and invalidates every reader that read before it. */
    private fun probeNow(now: Long) {
        round++
        probedAt = clockMillis()
        probedIn = now
        registeredSinceProbe = 0
        probeCount++
        probe()
    }

    /**
     * Called on a full registry in snapshot [now]: reaps and probes when allowed, else returns
     * false. True when the registry has room for one more path.
     */
    private fun makeRoom(now: Long): Boolean {
        // ponytail: a frame longer than REAP_GRACE_MS can reap a live entry early; safe (P3, its
        // reader re-registers), at most one probe per grace period. Upgrade: a host frame signal.
        if (probedIn == now || clockMillis() - probedAt < REAP_GRACE_MS) return false
        reap()
        if (byKey.size >= limit) limit *= 2
        probeNow(now)
        return byKey.size < limit
    }

    /** Drops every entry no [entryFor] call stamped since the last probe, and republishes. */
    private fun reap() {
        byKey.values.removeAll { it.lastRound < round }
        byRaw.values.removeAll { it.lastRound < round }
        pending.removeAll { it.lastRound < round }
        val nextMap = HashMap<String, Entry>()
        val nextInterior = HashSet<String>()
        for ((key, entry) in published) {
            if (entry.lastRound < round) continue
            nextMap[key] = entry
            addAncestors(key, nextInterior)
        }
        published = nextMap
        publishedInterior = nextInterior
    }

    private fun publishPending(now: Long) {
        val ready = pending.filter { it.createdIn != now }
        if (ready.isEmpty()) return
        val nextMap = HashMap(published)
        val nextInterior = HashSet(publishedInterior)
        for (entry in ready) {
            entry.publishedAt = now
            nextMap[entry.key] = entry
            addAncestors(entry.key, nextInterior)
        }
        pending.removeAll { it.createdIn != now }
        published = nextMap
        publishedInterior = nextInterior
    }

    private fun addAncestors(key: String, into: MutableSet<String>) {
        var slash = key.lastIndexOf('/')
        while (slash > 0) {
            into += key.substring(0, slash)
            slash = key.lastIndexOf('/', slash - 1)
        }
    }

    companion object {
        /** The starting and minimum limit on tracked paths. */
        internal const val TRACKED_PATH_BOUND = 4096

        /** How long after a probe a full registry refuses to reap, in milliseconds. */
        internal const val REAP_GRACE_MS = 1_000L

        private fun isAliasedIndex(segment: String): Boolean =
            segment.toIntOrNull() != null && !CANONICAL_INDEX.matches(segment)
    }
}

/**
 * The canonical key a `DataModel.set` at [segments] invalidates, computed from the tree before the
 * write: the written pointer, or the shallowest path it creates or converts to a container, or the
 * array it pads past its end. Array indices are written canonically (`01` becomes `1`).
 */
internal fun setInvalidationRoot(old: JsonObject, segments: List<String>): String {
    val key = StringBuilder()
    var node: JsonElement = old
    for ((i, segment) in segments.withIndex()) {
        val last = i == segments.lastIndex
        val child: JsonElement =
            when (val current = node) {
                is JsonObject -> {
                    key.append('/').append(DataModel.encodeSegment(segment))
                    current[segment] ?: return key.toString()
                }
                is JsonArray -> {
                    val index = segment.toIntOrNull()
                    if (index == null || index < 0 || index > current.size) return key.toString()
                    key.append('/').append(index)
                    if (index == current.size) return key.toString()
                    current[index]
                }
                else -> return key.toString()
            }
        if (!last && child !is JsonObject && child !is JsonArray) return key.toString()
        node = child
    }
    return key.toString()
}

/**
 * The canonical key a `DataModel.delete` at [segments] invalidates: the deleted pointer, or its
 * array when an element is removed, because later indices shift.
 */
internal fun deleteInvalidationRoot(old: JsonObject, segments: List<String>): String {
    val key = StringBuilder()
    var node: JsonElement? = old
    for ((i, segment) in segments.withIndex()) {
        val last = i == segments.lastIndex
        when (val current = node) {
            is JsonObject -> {
                key.append('/').append(DataModel.encodeSegment(segment))
                node = current[segment]
            }
            is JsonArray -> {
                if (last) return key.toString()
                val index = segment.toIntOrNull() ?: return key.toString()
                key.append('/').append(index)
                node = current.getOrNull(index)
            }
            else -> return key.toString()
        }
    }
    return key.toString()
}

/** A list index as a JSON Pointer writes it: digits only, no leading zero, no sign. */
internal val CANONICAL_INDEX = Regex("^(0|[1-9][0-9]*)$")
