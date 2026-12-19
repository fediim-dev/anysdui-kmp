package dev.fediim.anysdui.compose.media

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitViewController
import dev.fediim.anysdui.compose.foundation.AudioPlayerRenderer
import dev.fediim.anysdui.compose.foundation.VideoRenderer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.delay
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.currentItem
import platform.AVFoundation.pause
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVKit.AVPlayerViewController
import platform.Foundation.NSURL

@OptIn(ExperimentalForeignApi::class)
actual val PlatformVideoRenderer: VideoRenderer? = VideoRenderer { url, _, modifier, onError ->
    // AVPlayerViewController has no poster slot; the poster is not shown on iOS (L8).
    AvPlayerController(url, onError, modifier.fillMaxWidth().aspectRatio(16f / 9f))
}

@OptIn(ExperimentalForeignApi::class)
actual val PlatformAudioPlayerRenderer: AudioPlayerRenderer? =
    AudioPlayerRenderer { url, description, modifier, onError ->
        // The visible title is the screen-reader label, so it is not repeated as a description.
        Column(modifier) {
            if (!description.isNullOrBlank()) {
                Text(description, style = MaterialTheme.typography.titleSmall)
            }
            AvPlayerController(url, onError, Modifier.fillMaxWidth().height(AUDIO_CONTROLS_HEIGHT))
        }
    }

private val AUDIO_CONTROLS_HEIGHT = 96.dp

/**
 * Paused `AVPlayer` in a system controller; paused and emptied when it leaves composition or [url]
 * changes. A URL `NSURL` cannot parse is reported to [onError] and draws nothing.
 */
@Composable
private fun AvPlayerController(url: String, onError: (Throwable?) -> Unit, modifier: Modifier) {
    // The controller factory runs once, so a new url rebuilds the controller and releases the old.
    key(url) { AvPlayerControllerFor(url, onError, modifier) }
}

@OptIn(ExperimentalForeignApi::class)
@Composable
private fun AvPlayerControllerFor(url: String, onError: (Throwable?) -> Unit, modifier: Modifier) {
    val reportError = rememberUpdatedState(onError)
    val nsUrl = remember { NSURL.URLWithString(url) }
    if (nsUrl == null) {
        LaunchedEffect(Unit) { reportError.value(null) }
        return
    }
    val player = remember { AVPlayer(uRL = nsUrl) }
    // ponytail: polls the item status once a second; observe it with KVO if latency matters.
    LaunchedEffect(player) {
        while (player.currentItem?.status != AVPlayerItemStatusFailed) delay(1_000)
        reportError.value(null)
    }
    UIKitViewController(
        factory = { AVPlayerViewController().also { it.player = player } },
        modifier = modifier,
        onRelease = {
            player.pause()
            player.replaceCurrentItemWithPlayerItem(null)
            it.player = null
        },
    )
}
