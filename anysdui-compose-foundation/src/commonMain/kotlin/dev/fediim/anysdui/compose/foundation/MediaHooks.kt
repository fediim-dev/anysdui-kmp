package dev.fediim.anysdui.compose.foundation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

// The reason a media placeholder shows when no origin is allowed. It carries no URL or host.
internal const val MEDIA_DISABLED = "media playback is not enabled"

/**
 * Plays the `Video` component's media. The app provides one through [LocalVideoRenderer]; the
 * optional `anysdui-compose-media` module has ready-made ones.
 *
 * [Invariant] Called only for a URL [LocalMediaSourcePolicy] allows, and [url] is the absolute URL
 * as the policy normalised it. [posterUrl] is null when the poster was refused or absent. [onError]
 * may be called any number of times. The renderer releases its player when it leaves composition.
 */
fun interface VideoRenderer {
    @Composable
    fun Video(url: String, posterUrl: String?, modifier: Modifier, onError: (Throwable?) -> Unit)
}

/**
 * Plays the `AudioPlayer` component's media. The app provides one through
 * [LocalAudioPlayerRenderer].
 *
 * [Invariant] Called only for a URL [LocalMediaSourcePolicy] allows, and [url] is the absolute URL
 * as the policy normalised it. [description] is the title and the screen-reader label. [onError]
 * may be called any number of times. The renderer releases its player when it leaves composition.
 */
fun interface AudioPlayerRenderer {
    @Composable
    fun AudioPlayer(
        url: String,
        description: String?,
        modifier: Modifier,
        onError: (Throwable?) -> Unit,
    )
}

/** The [VideoRenderer] `Video` plays through; null (the default) draws a labelled placeholder. */
val LocalVideoRenderer: ProvidableCompositionLocal<VideoRenderer?> = staticCompositionLocalOf {
    null
}

/**
 * The [AudioPlayerRenderer] `AudioPlayer` plays through; null (the default) draws a labelled
 * placeholder.
 */
val LocalAudioPlayerRenderer: ProvidableCompositionLocal<AudioPlayerRenderer?> =
    staticCompositionLocalOf {
        null
    }

/**
 * The origins media may be played from, checked like [LocalImageSourcePolicy] but separate from it:
 * allowing an image origin does not allow streaming from it. The default allows nothing.
 *
 * [Anti-Pattern] The check covers the first URL only. The platform player follows redirects and
 * resolves DNS itself, so a redirect from an allowed origin is not re-checked.
 */
val LocalMediaSourcePolicy: ProvidableCompositionLocal<ImageSourcePolicy> =
    staticCompositionLocalOf {
        ImageSourcePolicy()
    }
