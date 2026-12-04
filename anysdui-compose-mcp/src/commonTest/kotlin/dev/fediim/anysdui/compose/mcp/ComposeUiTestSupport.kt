package dev.fediim.anysdui.compose.mcp

/**
 * Whether `runComposeUiTest` can run on this target: true on the JVM and under `wasmJsBrowserTest`,
 * false under `jsBrowserTest`, where the Compose UI test harness throws a `ReferenceError` for
 * skiko's missing JS bindings before any test code runs.
 */
internal expect val composeUiTestSupported: Boolean
