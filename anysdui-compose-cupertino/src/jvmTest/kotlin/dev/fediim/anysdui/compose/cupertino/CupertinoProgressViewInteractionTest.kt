package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.compose.cupertino.anysdui.generated.ComposeCupertinoRenderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ThemeMode
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * #1478: the progress bar exposes its clamped value or its indeterminate state to screen readers
 * and draws it at exact edges; none of the five feedback components takes `enabled`.
 *
 * [Invariant] The test density is 1, so a pixel is a dp, and the mode is pinned to light.
 */
@OptIn(ExperimentalTestApi::class)
class CupertinoProgressViewInteractionTest {

    private val catalogFile =
        listOf(
                File("../contract/catalogs/compose-cupertino-catalog.json"),
                File("contract/catalogs/compose-cupertino-catalog.json"),
            )
            .first { it.exists() }

    private fun controller(): SduiTestController =
        SduiTestController(
            listOf(
                CatalogRegistration(
                    ComposeCupertinoRenderer,
                    CatalogValidator.fromJsonString(catalogFile.readText()),
                )
            )
        )

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun ComposeUiTest.show(
        controller: SduiTestController,
        value: String?,
        data: String = """{"p":null,"s":"0.5","o":{"a":1}}""",
        direction: LayoutDirection = LayoutDirection.Ltr,
    ) {
        controller.createSurface(
            listOf(
                json(
                    """{"id":"root","component":"CupertinoProgressView"${if (value != null) ""","value":$value""" else ""}}"""
                )
            ),
            json(data),
        )
        controller.host.getSurface(controller.surfaceId)!!.updateMode(ThemeMode.LIGHT)
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Box(Modifier.size(300.dp, 20.dp).testTag("host")) { SduiTestSurface(controller) }
            }
        }
        waitForIdle()
    }

    private val bar = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

    private fun ComposeUiTest.info(): ProgressBarRangeInfo? =
        onNode(bar).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)

    private fun ComposeUiTest.valueOf(value: String?, data: String? = null): ProgressBarRangeInfo? {
        val controller = controller()
        if (data == null) show(controller, value) else show(controller, value, data)
        val info = info()
        controller.close()
        return info
    }

    @Test
    fun aNumberIsExposedInTheRangeZeroToOneAndClampedAndDataMovesIt() = runComposeUiTest {
        assertEquals(ProgressBarRangeInfo(0.5f, 0f..1f), valueOf("0.5"))
        assertEquals(ProgressBarRangeInfo(0f, 0f..1f), valueOf("-1"))
        assertEquals(ProgressBarRangeInfo(1f, 0f..1f), valueOf("2"))
        val controller = controller()
        show(controller, """{"@path":"/p"}""", """{"p":0.25}""")
        assertEquals(ProgressBarRangeInfo(0.25f, 0f..1f), info())
        controller.updateDataModel("/p", JsonPrimitive(0.75))
        waitForIdle()
        assertEquals(ProgressBarRangeInfo(0.75f, 0f..1f), info())
        controller.close()
    }

    @Test
    fun nothingButANumberIsIndeterminateAndALaterNumberBecomesDeterminate() = runComposeUiTest {
        assertEquals(ProgressBarRangeInfo.Indeterminate, valueOf(null))
        assertEquals(ProgressBarRangeInfo.Indeterminate, valueOf("""{"@path":"/none"}"""))
        assertEquals(ProgressBarRangeInfo.Indeterminate, valueOf("""{"@path":"/s"}"""))
        assertEquals(ProgressBarRangeInfo.Indeterminate, valueOf("""{"@path":"/o"}"""))
        assertEquals(ProgressBarRangeInfo.Indeterminate, valueOf("""{"@path":"/p"}"""))
        val controller = controller()
        show(controller, """{"@path":"/none"}""")
        assertEquals(ProgressBarRangeInfo.Indeterminate, info())
        controller.updateDataModel("/none", JsonPrimitive(0.5))
        waitForIdle()
        assertEquals(ProgressBarRangeInfo(0.5f, 0f..1f), info())
        controller.close()
    }

    @Test
    fun theBarIsNotInteractive() = runComposeUiTest {
        for (value in listOf("0.5", null)) {
            val controller = controller()
            show(controller, value)
            val config = onNode(bar).fetchSemanticsNode().config
            assertTrue(!config.contains(SemanticsActions.SetProgress), "$value has SetProgress")
            assertTrue(!config.contains(SemanticsActions.OnClick), "$value has a click action")
            assertNull(config.getOrNull(SemanticsProperties.Role))
            controller.close()
        }
    }

    // --- pixels
    // -----------------------------------------------------------------------------------

    private val tint = CupertinoColor.Tint.light
    private val track = CupertinoColor.Track.light

    private fun ComposeUiTest.row(
        value: String,
        direction: LayoutDirection = LayoutDirection.Ltr,
    ): List<Color> {
        val controller = controller()
        show(controller, value, direction = direction)
        val pixels = onNodeWithTag("host").captureToImage().toPixelMap()
        controller.close()
        return List(300) { pixels[it, 2] }
    }

    private fun Color.near(other: Color) =
        abs(red - other.red) < 0.01f &&
            abs(green - other.green) < 0.01f &&
            abs(blue - other.blue) < 0.01f

    @Test
    fun theBarIsFourDpTallAsWideAsItsParentAndFillsFromTheStart() = runComposeUiTest {
        val controller = controller()
        show(controller, "0.5")
        val size = onNode(bar).fetchSemanticsNode().size
        assertEquals(4, size.height)
        assertEquals(300, size.width)
        controller.close()

        val half = row("0.5")
        assertTrue(half[74].near(tint), "left of the middle")
        assertTrue(half[225].near(track), "right of the middle")
        assertTrue(half[148].near(tint) && half[152].near(track), "the edge is at 150")
    }

    @Test
    fun zeroDrawsNoFillAndOneNoTrack() = runComposeUiTest {
        assertEquals(0, row("0").subList(3, 297).count { it.near(tint) })
        assertEquals(0, row("1").subList(3, 297).count { it.near(track) })
        assertTrue(row("1")[150].near(tint))
    }

    @Test
    fun aRightToLeftLayoutFillsFromTheRight() = runComposeUiTest {
        val rtl = row("0.25", LayoutDirection.Rtl)
        assertTrue(rtl[260].near(tint), "fill at the right")
        assertTrue(rtl[40].near(track), "track at the left")
    }

    // --- enabled
    // ----------------------------------------------------------------------------------

    @Test
    fun noFeedbackComponentTakesEnabledOrADisabledState() {
        val text = catalogFile.readText()
        val components = Json.parseToJsonElement(text).jsonObject["components"]!!.jsonObject
        for (name in
            listOf(
                "CupertinoTooltipBox",
                "CupertinoTooltip",
                "CupertinoToast",
                "CupertinoToastHost",
                "CupertinoProgressView",
            )) {
            val entry = components[name].toString()
            assertTrue("\"enabled\":" !in entry, "$name takes enabled")
            assertTrue("\"disabled\"" !in entry, "$name has a disabled state")
        }
        // Control: a component that does take it.
        assertTrue("\"enabled\":" in components["CupertinoButton"].toString())
    }
}
