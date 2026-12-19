package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #1446: `Video` and `AudioPlayer` play through a host renderer only for an origin the media policy
 * allows; every other case draws today's placeholder. Skipped on Kotlin/JS ([IgnoreOnJs]).
 */
@OptIn(ExperimentalTestApi::class)
class MediaHookTest {

    private val origin = "https://media.example.com"
    private val allowing = ImageSourcePolicy(setOf(origin))
    private val reason = "no native player in this version"

    private fun pairs(vararg values: Pair<String, String?>) = values.toList()

    private class Recorder {
        val videos = mutableListOf<Pair<String, String?>>()
        val audios = mutableListOf<Pair<String, String?>>()
        val video = VideoRenderer { url, poster, _, _ -> videos += url to poster }
        val audio = AudioPlayerRenderer { url, description, _, _ -> audios += url to description }
    }

    @Composable
    private fun Providing(
        policy: ImageSourcePolicy?,
        recorder: Recorder?,
        content: @Composable () -> Unit,
    ) {
        CompositionLocalProvider(
            LocalVideoRenderer provides recorder?.video,
            LocalAudioPlayerRenderer provides recorder?.audio,
            LocalMediaSourcePolicy provides (policy ?: ImageSourcePolicy()),
            content = content,
        )
    }

    @Test
    @IgnoreOnJs
    fun withoutARendererTheCurrentPlaceholdersDraw() = runComposeUiTest {
        setContent {
            Providing(allowing, null) {
                Column {
                    Video("$origin/a.mp4")
                    AudioPlayer("$origin/a.mp3", "Roar")
                }
            }
        }
        onNodeWithText(placeholderText("Video", platformName, reason)).assertExists()
        onNodeWithText(placeholderText("Audio", platformName, reason)).assertExists()
        onNodeWithText("Roar").assertExists()
    }

    @Test
    @IgnoreOnJs
    fun anAllowedUrlReachesTheRendererResolvedAndTheForeignPosterIsNull() = runComposeUiTest {
        val recorder = Recorder()
        setContent {
            Providing(ImageSourcePolicy(setOf(origin), baseOrigin = origin), recorder) {
                Column {
                    Video("$origin/a.mp4", "$origin/poster.png")
                    Video("/clips/b.mp4", "https://other.example.com/poster.png")
                    AudioPlayer("$origin/a.mp3", "Roar")
                }
            }
        }
        waitForIdle()
        assertEquals(
            pairs(
                "$origin/a.mp4" to "$origin/poster.png",
                "$origin/clips/b.mp4" to null,
            ),
            recorder.videos,
        )
        assertEquals(pairs("$origin/a.mp3" to "Roar"), recorder.audios)
    }

    @Test
    @IgnoreOnJs
    fun oneCompositionPlaysTheAllowedNodesAndPlaceholdersTheRefusedOnes() = runComposeUiTest {
        val recorder = Recorder()
        setContent {
            Providing(allowing, recorder) {
                Column {
                    Video("$origin/ok.mp4")
                    Video("https://evil.example.org/no.mp4")
                    AudioPlayer("$origin/ok.mp3", "Allowed title")
                    AudioPlayer("https://evil.example.org/no.mp3", "Refused title")
                }
            }
        }
        waitForIdle()
        assertEquals(pairs("$origin/ok.mp4" to null), recorder.videos)
        assertEquals(pairs("$origin/ok.mp3" to "Allowed title"), recorder.audios)
        onNodeWithText(placeholderText("Video", platformName, IMAGE_ORIGIN_REFUSED)).assertExists()
        onNodeWithText(placeholderText("Audio", platformName, IMAGE_ORIGIN_REFUSED)).assertExists()
        onNodeWithText("Refused title").assertExists()
    }

    @Test
    @IgnoreOnJs
    fun aRefusedUrlNeverReachesTheRendererAndTheReasonLeaksNothing() = runComposeUiTest {
        val recorder = Recorder()
        val refused =
            listOf(
                "https://other.example.com/a.mp4",
                "http://media.example.com/a.mp4",
                "https://user:pw@media.example.com/a.mp4",
            )
        setContent {
            Providing(allowing, recorder) { Column { refused.forEach { Video(it) } } }
        }
        waitForIdle()
        assertTrue(recorder.videos.isEmpty())
        onAllNodesWithText(placeholderText("Video", platformName, IMAGE_ORIGIN_REFUSED))
            .assertCountEquals(refused.size)
        onAllNodesWithText("media.example", substring = true).assertCountEquals(0)
        onAllNodesWithText("other.example", substring = true).assertCountEquals(0)
    }

    @Test
    @IgnoreOnJs
    fun withNoOriginAllowedThePlaceholderSaysMediaIsNotEnabled() = runComposeUiTest {
        val recorder = Recorder()
        setContent {
            Providing(null, recorder) {
                Column {
                    Video("$origin/a.mp4")
                    AudioPlayer("$origin/a.mp3")
                }
            }
        }
        waitForIdle()
        assertTrue(recorder.videos.isEmpty() && recorder.audios.isEmpty())
        onNodeWithText(placeholderText("Video", platformName, MEDIA_DISABLED)).assertExists()
        onNodeWithText(placeholderText("Audio", platformName, MEDIA_DISABLED)).assertExists()
    }

    @Test
    @IgnoreOnJs
    fun rendererErrorsReachDiagnosticsWithTheClassNameOnly() = runComposeUiTest {
        val lines = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { lines += it }
        try {
            val secret = IllegalStateException("$origin/secret")
            val video = VideoRenderer { _, _, _, onError ->
                SideEffect {
                    onError(secret)
                    onError(null)
                }
            }
            val audio = AudioPlayerRenderer { _, _, _, onError -> SideEffect { onError(secret) } }
            setContent {
                CompositionLocalProvider(
                    LocalVideoRenderer provides video,
                    LocalAudioPlayerRenderer provides audio,
                    LocalMediaSourcePolicy provides allowing,
                ) {
                    Column {
                        Video("$origin/a.mp4")
                        AudioPlayer("$origin/a.mp3")
                    }
                }
            }
            waitForIdle()
        } finally {
            SduiDiagnostics.handler = original
        }
        assertEquals(
            listOf(
                "AnySDUI: a Video player reported an error (IllegalStateException).",
                "AnySDUI: a Video player reported an error (no cause).",
                "AnySDUI: an AudioPlayer player reported an error (IllegalStateException).",
            ),
            lines,
        )
    }
}
