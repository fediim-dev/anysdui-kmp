package dev.fediim.anysdui.compose.material3

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.fediim.anysdui.compose.material3.anysdui.generated.ComposeMaterial3Renderer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.MotionPolicy
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.SurfaceHostLimits
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** `LoadingPlaceholder` in the `loadingComponent` slot. */
@OptIn(ExperimentalTestApi::class)
class LoadingPlaceholderTest {
    private val root = """{"id":"root","component":"M3Column","content":["a","b"]}"""

    private fun pixels(node: androidx.compose.ui.test.SemanticsNodeInteraction): List<Int> {
        val map = node.captureToImage().toPixelMap()
        return List(map.width * map.height) { map.buffer[it] }
    }

    @Test
    fun aChildNotSentYetShowsTheLoadingPlaceholderThenTheChild() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf("""{"id":"root","component":"M3Column","content":["late"]}"""),
            loadingComponent = { LoadingPlaceholder(it) },
        )
        onAllNodesWithContentDescription("Loading").assertCountEquals(1)
        onAllNodesWithText("late", substring = true).assertCountEquals(0)
        onAllNodesWithText("Missing", substring = true).assertCountEquals(0)
        controller.updateComponents(listOf(json(text("late", "here"))))
        waitForIdle()
        onNodeWithText("here").assertIsDisplayed()
        onAllNodesWithContentDescription("Loading").assertCountEquals(0)
        controller.close()
    }

    @Test
    fun siblingPlaceholdersShimmerInSync() = runComposeUiTest {
        mainClock.autoAdvance = false
        val controller = controller()
        show(controller, listOf(root), loadingComponent = { LoadingPlaceholder(it) })
        mainClock.advanceTimeByFrame()
        val nodes = onAllNodesWithContentDescription("Loading")
        nodes.assertCountEquals(2)
        val start = pixels(nodes[0])
        mainClock.advanceTimeBy(400)
        val first = pixels(nodes[0])
        val second = pixels(nodes[1])
        assertEquals(first, second, "siblings are in step")
        assertNotEquals(start, first, "the placeholder animates")
        controller.close()
    }

    @Test
    fun underReducedMotionThePlaceholderIsStatic() = runComposeUiTest {
        mainClock.autoAdvance = false
        val host =
            SurfaceHost(
                validationMode = ValidationMode.LENIENT,
                limits = SurfaceHostLimits(),
                registrations =
                    listOf(
                        CatalogRegistration(
                            ComposeMaterial3Renderer,
                            CatalogValidator.fromJsonString(
                                contract("compose-material3-catalog.json").readText()
                            ),
                        )
                    ),
                motionPolicy = MotionPolicy.REDUCED,
            )
        host.apply(
            CreateSurface(
                "s",
                ComposeMaterial3Renderer.catalogId,
                components =
                    listOf(json("""{"id":"root","component":"M3Column","content":["a"]}""")),
            )
        )
        setContent {
            SduiSurface(
                host = host,
                surfaceId = "s",
                renderer = checkNotNull(host.registeredRenderer),
                loadingComponent = { LoadingPlaceholder(it) },
            )
        }
        mainClock.advanceTimeByFrame()
        val node = onAllNodesWithContentDescription("Loading")
        node.assertCountEquals(1)
        val start = pixels(node[0])
        mainClock.advanceTimeBy(400)
        assertEquals(start, pixels(node[0]))
    }

    @Test
    fun shimmerPhaseDependsOnlyOnFrameTime() {
        assertEquals(0f, shimmerPhase(0))
        assertEquals(0.5f, shimmerPhase(SHIMMER_PERIOD_MS / 2))
        assertEquals(shimmerPhase(300), shimmerPhase(300 + SHIMMER_PERIOD_MS))
    }
}
