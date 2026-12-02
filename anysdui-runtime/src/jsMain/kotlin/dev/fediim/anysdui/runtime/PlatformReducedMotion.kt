package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember

/**
 * [Invariant] Reads the `(prefers-reduced-motion: reduce)` media query and follows its `change`
 * event while in the composition. [Invariant] A browser or host without `matchMedia` reads false,
 * as Compose's own guard does.
 */
@Composable
internal actual fun platformReducedMotion(): State<Boolean> {
    val query = remember { reduceMotionQuery() }
    val reduced = remember(query) { mutableStateOf(queryMatches(query)) }
    DisposableEffect(query) {
        val handle = listenToQuery(query) { reduced.value = queryMatches(query) }
        // A change between the first read and the registration.
        reduced.value = queryMatches(query)
        onDispose { removeQueryListener(handle) }
    }
    return reduced
}

// Every js() body catches its own exception: no window (Node) or no matchMedia is no query.
private fun reduceMotionQuery(): Any? =
    js(
        "(function () { try { return window.matchMedia ? window.matchMedia('(prefers-reduced-motion: reduce)') : null; } catch (e) { return null; } })()"
    )

private fun queryMatches(query: Any?): Boolean =
    js(
        "(function () { try { return query != null && query.matches === true; } catch (e) { return false; } })()"
    )
        as Boolean

// addEventListener, else the older addListener; the handle keeps the query and the listener so the
// removal runs on the same objects.
private fun listenToQuery(query: Any?, onChange: () -> Unit): Any? =
    js(
        """(function () { try {
        if (query == null) return null;
        var listener = function () { onChange(); };
        if (query.addEventListener) query.addEventListener('change', listener);
        else if (query.addListener) query.addListener(listener);
        else return null;
        return { query: query, listener: listener };
    } catch (e) { return null; } })()"""
    )

private fun removeQueryListener(handle: Any?) {
    js(
        """(function () { try {
        if (handle == null) return;
        if (handle.query.removeEventListener) handle.query.removeEventListener('change', handle.listener);
        else if (handle.query.removeListener) handle.query.removeListener(handle.listener);
    } catch (e) {} })()"""
    )
}
