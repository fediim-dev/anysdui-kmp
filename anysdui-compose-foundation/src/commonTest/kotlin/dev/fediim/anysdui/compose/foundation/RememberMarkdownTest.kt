package dev.fediim.anysdui.compose.foundation

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** #1635: `rememberMarkdown` styles text and gates links outside any `SduiSurface`. */
@OptIn(ExperimentalTestApi::class)
class RememberMarkdownTest {

    @IgnoreOnJs
    @Test
    fun emphasisStrongAndCodeStyleTheirRanges() = runComposeUiTest {
        lateinit var annotated: AnnotatedString
        setContent { MaterialTheme { annotated = rememberMarkdown("**a** *b* `c`") } }
        waitForIdle()
        assertEquals("a b c", annotated.text)
        val styles = annotated.spanStyles
        assertTrue(
            styles.any { it.item.fontWeight == FontWeight.Bold && it.start == 0 && it.end == 1 },
            "$styles",
        )
        assertTrue(
            styles.any { it.item.fontStyle == FontStyle.Italic && it.start == 2 && it.end == 3 },
            "$styles",
        )
        assertTrue(
            styles.any {
                it.item.fontFamily == FontFamily.Monospace && it.start == 4 && it.end == 5
            },
            "$styles",
        )
    }

    @IgnoreOnJs
    @Test
    fun aLinkIsPlainTextWithoutACallbackOrForARefusedDestination() = runComposeUiTest {
        lateinit var noCallback: AnnotatedString
        lateinit var refused: AnnotatedString
        setContent {
            MaterialTheme {
                noCallback = rememberMarkdown("[x](https://a.example/p)")
                refused = rememberMarkdown("[x](javascript:alert)") {}
            }
        }
        waitForIdle()
        assertEquals("x", noCallback.text)
        assertTrue(noCallback.getLinkAnnotations(0, 1).isEmpty())
        assertEquals("x", refused.text)
        assertTrue(refused.getLinkAnnotations(0, 1).isEmpty())
    }

    @IgnoreOnJs
    @Test
    fun aLinkWithACallbackIsOneClickableAnnotation() = runComposeUiTest {
        lateinit var annotated: AnnotatedString
        setContent { MaterialTheme { annotated = rememberMarkdown("[x](https://a.example/p)") {} } }
        waitForIdle()
        val links = annotated.getLinkAnnotations(0, annotated.length)
        assertEquals(1, links.size)
        assertTrue(links.single().item is LinkAnnotation.Clickable)
    }

    @IgnoreOnJs
    @Test
    fun themeValuesReachHeadingsAndFences() = runComposeUiTest {
        lateinit var annotated: AnnotatedString
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(surfaceVariant = Color.Red),
                typography = Typography(titleLarge = TextStyle(fontSize = 40.sp)),
            ) {
                annotated = rememberMarkdown("# H\n```\ncode\n```")
            }
        }
        waitForIdle()
        assertTrue(
            annotated.spanStyles.any { it.item.fontSize == 40.sp },
            "${annotated.spanStyles}",
        )
        assertTrue(
            annotated.spanStyles.any { it.item.background == Color.Red },
            "${annotated.spanStyles}",
        )
    }
}
