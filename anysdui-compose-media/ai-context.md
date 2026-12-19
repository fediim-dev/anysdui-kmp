# Module Context: anysdui-compose-media
Optional Video and AudioPlayer players for the basic catalog.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
object dev.fediim.anysdui.compose.media.PlatformAudioPlayerRenderer — The platform's audio player, or null where this platform has none (desktop JVM). (anysdui-compose-media/src/commonMain/kotlin/dev/fediim/anysdui/compose/media/MediaPlayers.kt:23)
object dev.fediim.anysdui.compose.media.PlatformAudioPlayerRenderer (anysdui-compose-media/src/jvmMain/kotlin/dev/fediim/anysdui/compose/media/MediaPlayers.jvm.kt:10)
object dev.fediim.anysdui.compose.media.PlatformVideoRenderer — The platform's video player, or null where this platform has none (desktop JVM). (anysdui-compose-media/src/commonMain/kotlin/dev/fediim/anysdui/compose/media/MediaPlayers.kt:16)
object dev.fediim.anysdui.compose.media.PlatformVideoRenderer (anysdui-compose-media/src/jvmMain/kotlin/dev/fediim/anysdui/compose/media/MediaPlayers.jvm.kt:8)

## L2 — Signatures & Contracts
```kotlin
package dev.fediim.anysdui.compose.media

import dev.fediim.anysdui.compose.foundation.AudioPlayerRenderer
import dev.fediim.anysdui.compose.foundation.VideoRenderer

/**
 * Provide it with `LocalAudioPlayerRenderer provides PlatformAudioPlayerRenderer`; see [PlatformVideoRenderer]. The player shows play, pause and seek controls and, above them, the description as a title.
 */
expect val PlatformAudioPlayerRenderer: AudioPlayerRenderer?

actual val PlatformAudioPlayerRenderer: AudioPlayerRenderer?

/**
 * Provide it with `LocalVideoRenderer provides PlatformVideoRenderer`, together with an allowing `LocalMediaSourcePolicy`; the basic catalog's `Video` then plays and, without either, draws its labelled placeholder.
 * 
 *  Plays on Android (Media3 ExoPlayer), iOS (AVPlayer) and the web (an HTML `video` element). The
 *  poster is used on the web only. No platform autoplays, and each releases its player when the
 *  component leaves composition.
 */
expect val PlatformVideoRenderer: VideoRenderer?

actual val PlatformVideoRenderer: VideoRenderer?

```

## L3 — Guardrails
None.

## L3 — Design Tokens
None.

## L3 — Recipes
None.
