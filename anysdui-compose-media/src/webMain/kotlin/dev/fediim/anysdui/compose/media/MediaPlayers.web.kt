package dev.fediim.anysdui.compose.media

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.HtmlElementView
import dev.fediim.anysdui.compose.foundation.AudioPlayerRenderer
import dev.fediim.anysdui.compose.foundation.VideoRenderer
import kotlinx.browser.document
import org.w3c.dom.HTMLMediaElement

// ponytail: HtmlElementView overlays the canvas like McpAppView.web.kt does, so a scroll container
// does not clip the element (L11); upgrade when Compose clips web interop views.
actual val PlatformVideoRenderer: VideoRenderer? =
    VideoRenderer { url, posterUrl, modifier, onError ->
        HtmlMediaElement(
            tag = "video",
            url = url,
            poster = posterUrl,
            label = null,
            onError = onError,
            modifier = modifier.fillMaxWidth().aspectRatio(16f / 9f),
        )
    }

actual val PlatformAudioPlayerRenderer: AudioPlayerRenderer? =
    AudioPlayerRenderer { url, description, modifier, onError ->
        Column(modifier) {
            if (!description.isNullOrBlank()) {
                Text(description, style = MaterialTheme.typography.titleSmall)
            }
            HtmlMediaElement(
                tag = "audio",
                url = url,
                poster = null,
                label = description,
                onError = onError,
                modifier = Modifier.fillMaxWidth().height(AUDIO_CONTROLS_HEIGHT),
            )
        }
    }

private val AUDIO_CONTROLS_HEIGHT = 56.dp

/**
 * One `video` or `audio` element with native controls, paused until the user plays it.
 *
 * No `crossorigin` attribute is set, so the browser may send the media origin's own cookies (L17).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun HtmlMediaElement(
    tag: String,
    url: String,
    poster: String?,
    label: String?,
    onError: (Throwable?) -> Unit,
    modifier: Modifier,
) {
    val reportError = rememberUpdatedState(onError)
    // The factory runs once, so a new url, poster or label replaces the element (old one released).
    key(url, poster, label) {
        HtmlElementView(
            factory = {
                val element = document.createElement(tag) as HTMLMediaElement
                element.controls = true
                element.setAttribute("preload", "metadata")
                element.setAttribute("src", url)
                if (poster != null) element.setAttribute("poster", poster)
                if (!label.isNullOrBlank()) element.setAttribute("aria-label", label)
                element.addEventListener("error", { reportError.value(null) })
                element
            },
            modifier = modifier,
            onRelease = { element ->
                element.pause()
                element.removeAttribute("src")
                element.load()
            },
        )
    }
}
