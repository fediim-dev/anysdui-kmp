package dev.fediim.anysdui.compose.media

import dev.fediim.anysdui.compose.foundation.AudioPlayerRenderer
import dev.fediim.anysdui.compose.foundation.VideoRenderer

/**
 * The platform's video player, or null where this platform has none (desktop JVM). Provide it with
 * `LocalVideoRenderer provides PlatformVideoRenderer`, together with an allowing
 * `LocalMediaSourcePolicy`; the basic catalog's `Video` then plays and, without either, draws its
 * labelled placeholder.
 *
 * Plays on Android (Media3 ExoPlayer), iOS (AVPlayer) and the web (an HTML `video` element). The
 * poster is used on the web only. No platform autoplays, and each releases its player when the
 * component leaves composition.
 */
expect val PlatformVideoRenderer: VideoRenderer?

/**
 * The platform's audio player, or null where this platform has none (desktop JVM). Provide it with
 * `LocalAudioPlayerRenderer provides PlatformAudioPlayerRenderer`; see [PlatformVideoRenderer]. The
 * player shows play, pause and seek controls and, above them, the description as a title.
 */
expect val PlatformAudioPlayerRenderer: AudioPlayerRenderer?
