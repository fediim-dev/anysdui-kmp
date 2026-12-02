package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.AnysduiPlatform

/**
 * The platform this build of the runtime renders on, sent as the `anysduiPlatform` hint by default.
 *
 * [Invariant] Fixed by the compilation target, not the host OS: Android is ANDROID, iOS is IOS, the
 * JVM is DESKTOP (a JVM server or benchmark too), JS and Wasm are WEB.
 */
public expect fun detectedAnysduiPlatform(): AnysduiPlatform
