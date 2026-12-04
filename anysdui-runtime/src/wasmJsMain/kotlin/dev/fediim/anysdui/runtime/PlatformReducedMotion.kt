@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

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
    val query = remember { wasmReduceMotionQuery() }
    val reduced = remember(query) { mutableStateOf(wasmQueryMatches(query)) }
    DisposableEffect(query) {
        val handle = wasmListenToQuery(query) { reduced.value = wasmQueryMatches(query) }
        // A change between the first read and the registration.
        reduced.value = wasmQueryMatches(query)
        onDispose { wasmRemoveQueryListener(handle) }
    }
    return reduced
}

// Every body catches its own exception: no window or no matchMedia is no query.
@JsFun(
    "() => { try { return window.matchMedia ? window.matchMedia('(prefers-reduced-motion: reduce)') : null; } catch (e) { return null; } }"
)
private external fun wasmReduceMotionQuery(): JsAny?

@JsFun(
    "(query) => { try { return query != null && query.matches === true; } catch (e) { return false; } }"
)
private external fun wasmQueryMatches(query: JsAny?): Boolean

// addEventListener, else the older addListener; the handle keeps the query and the listener so the
// removal runs on the same objects.
@JsFun(
    """(query, onChange) => { try {
        if (query == null) return null;
        const listener = () => { onChange(); };
        if (query.addEventListener) query.addEventListener('change', listener);
        else if (query.addListener) query.addListener(listener);
        else return null;
        return { query: query, listener: listener };
    } catch (e) { return null; } }"""
)
private external fun wasmListenToQuery(query: JsAny?, onChange: () -> Unit): JsAny?

@JsFun(
    """(handle) => { try {
        if (handle == null) return;
        if (handle.query.removeEventListener) handle.query.removeEventListener('change', handle.listener);
        else if (handle.query.removeListener) handle.query.removeListener(handle.listener);
    } catch (e) {} }"""
)
private external fun wasmRemoveQueryListener(handle: JsAny?)
