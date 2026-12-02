@file:OptIn(ExperimentalMultiplatform::class)

package dev.fediim.anysdui.compose.media

/**
 * Skips a Compose UI test where `runComposeUiTest` cannot draw: Kotlin/JS (no skiko wasm) and
 * the Android host test, which has no Robolectric. `kotlin.test.Ignore` there; no effect elsewhere.
 */
@OptionalExpectation expect annotation class IgnoreWithoutComposeUiHost()
