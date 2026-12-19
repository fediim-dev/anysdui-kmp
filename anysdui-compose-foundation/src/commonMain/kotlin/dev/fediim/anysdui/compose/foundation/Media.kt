package dev.fediim.anysdui.compose.foundation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiPreferred
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.validation.SduiDiagnostics

/**
 * A video player. It plays only when the app provides a player and allows the origin of [url];
 * otherwise a labelled placeholder is drawn.
 *
 * @param url Address of the video.
 * @param posterUrl Address of an image shown before playback where the player supports it.
 */
@SduiPreferred
@SduiComponent
@SduiRole(SduiSemanticRole.DISPLAY, "media_video")
@Composable
fun Video(url: String, @SduiDefault("null") posterUrl: String? = null) {
    val renderer = LocalVideoRenderer.current
    if (renderer == null) {
        UnsupportedPlaceholder(
            "Video",
            "no native player in this version",
            modifier = nodeModifier(),
        )
        return
    }
    val policy = LocalMediaSourcePolicy.current
    val checked = remember(url, policy) { checkImageUrl(url, policy)?.toString() }
    if (checked == null) {
        UnsupportedPlaceholder("Video", mediaRefusal(policy), modifier = nodeModifier())
        return
    }
    val poster =
        remember(posterUrl, policy) { posterUrl?.let { checkImageUrl(it, policy)?.toString() } }
    val onError = remember { mediaErrorReporter("a Video player") }
    renderer.Video(checked, poster, nodeModifier(), onError)
}

/**
 * An audio player. It plays only when the app provides a player and allows the origin of [url];
 * otherwise a labelled placeholder is drawn.
 *
 * @param url Address of the audio.
 * @param description Title of the audio and its screen-reader label.
 */
@SduiPreferred
@SduiComponent
@SduiRole(SduiSemanticRole.DISPLAY, "media_audio")
@Composable
fun AudioPlayer(url: String, @SduiDefault("null") description: String? = null) {
    val renderer = LocalAudioPlayerRenderer.current
    if (renderer == null) {
        UnsupportedPlaceholder(
            "Audio",
            "no native player in this version",
            description,
            nodeModifier(),
        )
        return
    }
    val policy = LocalMediaSourcePolicy.current
    val checked = remember(url, policy) { checkImageUrl(url, policy)?.toString() }
    if (checked == null) {
        UnsupportedPlaceholder("Audio", mediaRefusal(policy), description, nodeModifier())
        return
    }
    val onError = remember { mediaErrorReporter("an AudioPlayer player") }
    renderer.AudioPlayer(checked, description, nodeModifier(), onError)
}

private fun mediaRefusal(policy: ImageSourcePolicy): String =
    if (policy.allowedOrigins.isEmpty()) MEDIA_DISABLED else IMAGE_ORIGIN_REFUSED

// The line names the component and the exception class, never the URL, a host or the message.
private fun mediaErrorReporter(player: String): (Throwable?) -> Unit = { cause ->
    SduiDiagnostics.report(
        "AnySDUI: $player reported an error (${cause?.let { it::class.simpleName } ?: "no cause"})."
    )
}
