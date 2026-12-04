package dev.fediim.anysdui.validation.validation

import dev.fediim.anysdui.validation.AnysduiInternalApi

/**
 * Most characters of an error path kept before the cut: the classifier's walk bound. A cut path is
 * these characters plus [CUT_MARK]. Shared with `SurfaceHost`, which cuts the path of an error it
 * keeps.
 */
@AnysduiInternalApi const val MAX_ERROR_PATH_CHARS = 256

private const val CUT_MARK = '…'

/**
 * [key] as one RFC 6901 reference token: `~` is written `~0` and `/` is written `~1`.
 *
 * [Invariant] `~` is escaped first, so the `~` of a written `~1` is never escaped again. Every key
 * an agent chose goes through here before it joins an error path; [decodePointerSegment] is its
 * inverse.
 */
internal fun pointerSegment(key: String): String = key.replace("~", "~0").replace("/", "~1")

/**
 * The key [segment] stands for: `~1` is read as `/`, then `~0` as `~`.
 *
 * [Invariant] `~1` is decoded first, so the text `~01` gives `~1` and not `/`.
 */
internal fun decodePointerSegment(segment: String): String =
    segment.replace("~1", "/").replace("~0", "~")

/**
 * [parent] followed by `/` and [step] escaped by [pointerSegment], cut by [cutPath]. A [parent]
 * that is already a cut path is returned as it is, so a walk below a long path copies nothing; a
 * step is read for at most [MAX_ERROR_PATH_CHARS] + 1 characters before it is escaped.
 */
internal fun childPath(parent: String, step: String): String {
    if (parent.length >= MAX_ERROR_PATH_CHARS && parent.last() == CUT_MARK) return parent
    if (parent.length > MAX_ERROR_PATH_CHARS) return cutPath(parent)
    return cutPath(parent + "/" + pointerSegment(step.take(MAX_ERROR_PATH_CHARS + 1)))
}

/**
 * The first [MAX_ERROR_PATH_CHARS] characters of [path] and `…` when it is longer, never ending the
 * kept part on the first half of a surrogate pair or on the `~` that opens an escape.
 */
@AnysduiInternalApi
fun cutPath(path: String): String {
    if (path.length <= MAX_ERROR_PATH_CHARS) return path
    val taken = path.take(MAX_ERROR_PATH_CHARS).dropLastWhile { it.isHighSurrogate() }
    // A `~` is always the start of an escape in an escaped path, so a trailing one is half of it.
    val kept = if (taken.endsWith('~')) taken.dropLast(1) else taken
    return kept + CUT_MARK
}
