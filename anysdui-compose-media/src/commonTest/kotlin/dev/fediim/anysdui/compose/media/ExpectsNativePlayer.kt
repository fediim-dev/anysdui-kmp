package dev.fediim.anysdui.compose.media

/** Whether this target ships a player: Android, iOS and web do; desktop JVM does not. */
expect val expectsNativePlayer: Boolean
