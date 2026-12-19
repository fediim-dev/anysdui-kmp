package dev.fediim.anysdui.compose.media

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import dev.fediim.anysdui.compose.foundation.AudioPlayerRenderer
import dev.fediim.anysdui.compose.foundation.VideoRenderer

actual val PlatformVideoRenderer: VideoRenderer? = VideoRenderer { url, _, modifier, onError ->
    // Media3's PlayerView has no poster slot; the poster is not shown on Android (L8).
    val player = rememberExoPlayer(url, onError)
    AndroidView(
        factory = { context -> playerView(context, player) },
        modifier = modifier.fillMaxWidth().aspectRatio(16f / 9f),
        // A new url builds a new player; the view is kept, so it is bound again here.
        update = { it.player = player },
    )
}

actual val PlatformAudioPlayerRenderer: AudioPlayerRenderer? =
    AudioPlayerRenderer { url, description, modifier, onError ->
        val player = rememberExoPlayer(url, onError)
        // The visible title is the screen-reader label, so it is not repeated as a description.
        Column(modifier) {
            if (!description.isNullOrBlank()) {
                Text(description, style = MaterialTheme.typography.titleSmall)
            }
            AndroidView(
                factory = { context -> audioPlayerView(context, player) },
                modifier = Modifier.fillMaxWidth().height(AUDIO_CONTROLS_HEIGHT),
                update = { it.player = player },
            )
        }
    }

private val AUDIO_CONTROLS_HEIGHT = 96.dp

private fun playerView(context: Context, player: Player): PlayerView =
    PlayerView(context).also { it.player = player }

// The controller is always shown, so play, pause and seek stay reachable without video.
@androidx.annotation.OptIn(UnstableApi::class)
private fun audioPlayerView(context: Context, player: Player): PlayerView =
    playerView(context, player).apply {
        controllerShowTimeoutMs = 0
        controllerHideOnTouch = false
        showController()
    }

/**
 * One paused ExoPlayer per [url], paused when the screen stops and released when it leaves
 * composition; errors go to [onError].
 */
@Composable
private fun rememberExoPlayer(url: String, onError: (Throwable?) -> Unit): Player {
    val context = LocalContext.current
    val reportError = rememberUpdatedState(onError)
    val player =
        remember(url) {
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(MediaItem.fromUri(url))
                prepare()
                playWhenReady = false
            }
        }
    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    reportError.value(error)
                }
            }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(player, lifecycle) {
        val observer = pauseOnStop(player)
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return player
}

/** Pauses [player] on `ON_STOP`, so a backgrounded app never keeps playing. */
internal fun pauseOnStop(player: Player): LifecycleEventObserver =
    LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_STOP) player.pause()
    }
