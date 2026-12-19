@file:OptIn(ExperimentalMultiplatform::class)

package dev.fediim.anysdui.compose.foundation

/**
 * Skips a Compose UI test on Kotlin/JS only, where `runComposeUiTest` cannot draw: the browser test
 * bundle does not load skiko's wasm. `kotlin.test.Ignore` on JS; no effect elsewhere.
 */
@OptionalExpectation expect annotation class IgnoreOnJs()
