package dev.fediim.anysdui.compose.media

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.fediim.anysdui.compose.basic.AudioPlayer
import dev.fediim.anysdui.compose.basic.AudioPlayerRenderer
import dev.fediim.anysdui.compose.basic.ImageSourcePolicy
import dev.fediim.anysdui.compose.basic.LocalAudioPlayerRenderer
import dev.fediim.anysdui.compose.basic.LocalMediaSourcePolicy
import dev.fediim.anysdui.compose.basic.LocalVideoRenderer
import dev.fediim.anysdui.compose.basic.Video
import dev.fediim.anysdui.compose.basic.VideoRenderer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** #1756: this module's players under the basic catalog's media policy, on every target. */
@OptIn(ExperimentalTestApi::class)
class MediaPlayersTest {

    @Test
    fun eachTargetHasANativePlayerExceptDesktop() {
        assertEquals(expectsNativePlayer, PlatformVideoRenderer != null)
        assertEquals(expectsNativePlayer, PlatformAudioPlayerRenderer != null)
    }

    @Test
    @IgnoreWithoutComposeUiHost
    fun aRefusedOriginNeverReachesThePlatformPlayer() = runComposeUiTest {
        val reached = mutableListOf<String>()
        val video = VideoRenderer { url, poster, modifier, onError ->
            reached += url
            PlatformVideoRenderer?.Video(url, poster, modifier, onError)
        }
        val audio = AudioPlayerRenderer { url, description, modifier, onError ->
            reached += url
            PlatformAudioPlayerRenderer?.AudioPlayer(url, description, modifier, onError)
        }
        setContent {
            CompositionLocalProvider(
                LocalVideoRenderer provides video,
                LocalAudioPlayerRenderer provides audio,
                LocalMediaSourcePolicy provides
                    ImageSourcePolicy(setOf("https://media.example.com")),
            ) {
                Column {
                    Video("https://evil.example.org/a.mp4")
                    AudioPlayer("https://evil.example.org/a.mp3")
                }
            }
        }
        waitForIdle()
        assertTrue(reached.isEmpty())
        onAllNodesWithText("its origin is not allowed", substring = true).assertCountEquals(2)
        onAllNodesWithText("evil.example", substring = true).assertCountEquals(0)
    }
}
