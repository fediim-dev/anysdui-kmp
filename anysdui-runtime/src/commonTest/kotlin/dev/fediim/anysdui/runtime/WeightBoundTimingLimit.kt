package dev.fediim.anysdui.runtime

import kotlin.time.Duration

/**
 * How long one of the two weight-bound worst cases of `SafeRegexBudgetTimingTest` (33.5 million
 * steps) may take on this target: 1 s on native, 2 s on the JVM, Kotlin/JS and Kotlin/Wasm. JS and
 * Wasm measure 0.7 to 1 s on a loaded host; the JVM measures 0.85 to 1.7 s on an Intel
 * i9 at load 13 to 40. Both are operator decisions.
 */
internal expect val weightBoundCaseLimit: Duration
