@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package dev.fediim.anysdui.runtime

@JsFun("() => new Date().toISOString()") private external fun wasmIsoTimestamp(): String

public actual fun getCurrentIsoTimestamp(): String {
    return wasmIsoTimestamp()
}
