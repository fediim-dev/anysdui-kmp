package dev.fediim.anysdui.compose.media

import dev.fediim.anysdui.compose.foundation.AudioPlayerRenderer
import dev.fediim.anysdui.compose.foundation.VideoRenderer

// Desktop has no player in this version, so the basic catalog draws its placeholder naming Desktop
// and the reason (C1).
actual val PlatformVideoRenderer: VideoRenderer? = null

actual val PlatformAudioPlayerRenderer: AudioPlayerRenderer? = null
