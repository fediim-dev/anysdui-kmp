package dev.fediim.anysdui.compose.material3

import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.compose.material3.anysdui.generated.ComposeMaterial3Renderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceState
import dev.fediim.anysdui.runtime.animatedDp
import dev.fediim.anysdui.runtime.animatedFloat
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ColorToken
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ComponentOverrideSpec
import dev.fediim.anysdui.validation.ComponentStyleSpec
import dev.fediim.anysdui.validation.MotionDurationToken
import dev.fediim.anysdui.validation.MotionEasingToken
import dev.fediim.anysdui.validation.MotionSpringToken
import dev.fediim.anysdui.validation.MotionTransition
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemeMotion
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.decodeModifierOps
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * State transitions through real layout and drawing (RFC-0006 MOT-02): the §7 overshoot cases on
 * paths MD-3 can reach, and the two changes MD-4 makes for every theme (§6.4).
 */
@OptIn(ExperimentalTestApi::class)
class MotionStateTransitionsTest {

    private val catalogId = "urn:test:motion:1.0.0"

    /** What the probe components got from the accessors, frame after frame. */
    private val sides = mutableListOf<Dp>()
    private val ratios = mutableListOf<Float>()

    /** Three components, each reading its state-driven value as a hand-written component would. */
    private val renderer =
        object : CatalogRenderer {
            override val catalogId: String = this@MotionStateTransitionsTest.catalogId
            override val supportedComponentNames = setOf("Col", "Pad", "Side", "Ratio")

            override fun canRender(componentName: String) = true

            @Composable
            override fun Render(node: ComponentNode, scope: RenderScope) {
                when (node.component) {
                    "Col" -> scope.RenderChildren(node, "children")
                    // (a) a state block's own padding op, through the real modifier path.
                    "Pad" -> {
                        val ops = decodeModifierOps(node["modifier"]).getOrThrow()
                        Box(scope.modifier(node, ops).testTag(node.id)) {
                            Box(Modifier.size(10.dp))
                        }
                    }
                    // (b) a size that comes from a parameter.
                    "Side" -> {
                        val side = scope.animatedDp(node, "side", 48.dp)
                        sides += side
                        Box(Modifier.size(side).testTag(node.id))
                    }
                    // (c) a component Float.
                    "Ratio" -> {
                        val ratio = scope.animatedFloat(node, "ratio", 1f)
                        ratios += ratio
                        Box(Modifier.width(100.dp).aspectRatio(ratio).testTag(node.id))
                    }
                }
            }
        }

    private fun node(id: String, component: String, vararg props: Pair<String, JsonPrimitive>) =
        JsonObject(
            mapOf(
                "id" to JsonPrimitive(id),
                "component" to JsonPrimitive(component),
                "onClick" to JsonPrimitive("x"),
            ) + props
        )

    private fun props(vararg pairs: Pair<String, Number>) =
        JsonObject(pairs.associate { (k, v) -> k to JsonPrimitive(v) })

    private fun theme(motion: ThemeMotion) =
        ThemeSpec(
            mode = ThemeMode.LIGHT,
            motion = motion,
            components =
                mapOf(
                    "Pad" to
                        ComponentOverrideSpec(
                            states =
                                mapOf(
                                    "pressed" to
                                        ComponentStyleSpec(
                                            modifier =
                                                listOf(
                                                    JsonObject(
                                                        mapOf(
                                                            "type" to JsonPrimitive("padding"),
                                                            "all" to JsonPrimitive(24),
                                                        )
                                                    )
                                                )
                                        )
                                )
                        ),
                    "Side" to
                        ComponentOverrideSpec(
                            defaults = ComponentStyleSpec(properties = props("side" to 48)),
                            states =
                                mapOf(
                                    "pressed" to ComponentStyleSpec(properties = props("side" to 0))
                                ),
                        ),
                    "Ratio" to
                        ComponentOverrideSpec(
                            defaults = ComponentStyleSpec(properties = props("ratio" to 1)),
                            states =
                                mapOf(
                                    "pressed" to
                                        ComponentStyleSpec(properties = props("ratio" to 0.05))
                                ),
                        ),
                ),
        )

    private fun overshootCase(motion: ThemeMotion) = runComposeUiTest {
        sides.clear()
        ratios.clear()
        val state = SurfaceState("s", catalogId)
        state.apply(
            CreateSurface(
                "s",
                catalogId,
                components =
                    listOf(
                        JsonObject(
                            mapOf(
                                "id" to JsonPrimitive("root"),
                                "component" to JsonPrimitive("Col"),
                                "children" to
                                    JsonArray(
                                        listOf(
                                            JsonPrimitive("pad"),
                                            JsonPrimitive("side"),
                                            JsonPrimitive("ratio"),
                                        )
                                    ),
                            )
                        ),
                        node("pad", "Pad"),
                        node("side", "Side"),
                        node("ratio", "Ratio"),
                    ),
            )
        )
        state.updateTheme(theme(motion))
        mainClock.autoAdvance = false
        setContent {
            SduiSurface(
                state,
                renderer,
                errorComponent = { n, e -> throw AssertionError("render error in ${n.id}", e) },
            )
        }
        mainClock.advanceTimeBy(32)

        fun playFor(ms: Long) {
            var t = 0L
            while (t < ms) {
                mainClock.advanceTimeBy(16)
                t += 16
                // Every frame lays out and draws: a negative size or a ratio of 0 would throw here.
                onNodeWithTag("pad").assertExists()
                onNodeWithTag("side").assertExists()
                onNodeWithTag("ratio").assertExists()
            }
        }

        val presses =
            listOf("pad", "side", "ratio").associateWith { PressInteraction.Press(Offset.Zero) }
        presses.forEach { (id, press) ->
            runOnUiThread { state.interactionSourceFor(id).tryEmit(press) }
        }
        playFor(1000)
        presses.forEach { (id, press) ->
            runOnUiThread {
                state.interactionSourceFor(id).tryEmit(PressInteraction.Release(press))
            }
        }
        playFor(1000)

        assertTrue(
            sides.all { it.value in 0f..48f },
            "side stays between its values: ${sides.map { it.value }}",
        )
        assertTrue(ratios.all { it in 0.05f..1f }, "ratio stays between its values: $ratios")
        assertTrue(sides.any { it.value > 0f && it.value < 48f }, "the size did animate")
        assertTrue(ratios.any { it > 0.05f && it < 1f }, "the ratio did animate")
        assertEquals(0.05f, ratios.drop(1).first { it <= 0.05f })
    }

    @Test
    fun anEasingWithYOverOneNeverDrivesPaddingSizeOrAFloatOutOfRange() =
        overshootCase(
            ThemeMotion(
                durations = mapOf("d500" to MotionDurationToken(millis = 500)),
                easings =
                    mapOf("bouncy" to MotionEasingToken(cubic = listOf(0.2f, 1.5f, 0.8f, 1.5f))),
                defaultTransition = MotionTransition(duration = "d500", easing = "bouncy"),
            )
        )

    @Test
    fun aSpringAtHalfDampingNeverDrivesPaddingSizeOrAFloatOutOfRange() =
        overshootCase(
            ThemeMotion(
                springs = mapOf("bounce" to MotionSpringToken(0.5f, 400f)),
                defaultTransition = MotionTransition(spring = "bounce"),
            )
        )

    private fun registration() =
        CatalogRegistration(
            ComposeMaterial3Renderer,
            CatalogValidator.fromJsonString(
                listOf(
                        File("../contract/catalogs/compose-material3-catalog.json"),
                        File("contract/catalogs/compose-material3-catalog.json"),
                    )
                    .first { it.exists() }
                    .readText()
            ),
        )

    /** An `M3ElevatedButton` root; [containerColor] is the raw JSON of its `ColorRef`, if any. */
    private fun button(containerColor: String? = null): List<JsonObject> =
        listOf(
            Json.parseToJsonElement(
                """{"id":"root","component":"M3ElevatedButton","onClick":{"event":{"name":"go"}},"content":[]""" +
                    (containerColor?.let { ""","containerColor":$it""" } ?: "") +
                    "}"
            ) as JsonObject
        )

    @Test
    fun aHoveredContainerColourReachesThePixelInTheSameFrameOnAThemeWithoutMotion() =
        runComposeUiTest {
            val controller = SduiTestController(listOf(registration()))
            controller.createSurface(button())
            controller.host
                .getSurface("test")!!
                .updateTheme(
                    ThemeSpec(
                        mode = ThemeMode.LIGHT,
                        components =
                            mapOf(
                                "M3ElevatedButton" to
                                    ComponentOverrideSpec(
                                        states =
                                            mapOf(
                                                "hovered" to
                                                    ComponentStyleSpec(
                                                        properties =
                                                            JsonObject(
                                                                mapOf(
                                                                    "containerColor" to
                                                                        JsonPrimitive("#FF00FF00")
                                                                )
                                                            )
                                                    )
                                            )
                                    )
                            ),
                    )
                )
            setContent { SduiTestSurface(controller) }
            waitForIdle()
            assertEquals(emptyList(), controller.errors)
            val before =
                onRoot().captureToImage().toPixelMap().let { it[it.width / 2, it.height / 2] }
            assertTrue(before != Color(0xFF00FF00), "not green before the hover")

            runOnUiThread {
                controller.host
                    .getSurface("test")!!
                    .interactionSourceFor("root")
                    .tryEmit(HoverInteraction.Enter())
            }
            waitForIdle()
            val after =
                onRoot().captureToImage().toPixelMap().let { it[it.width / 2, it.height / 2] }
            assertEquals(Color(0xFF00FF00), after)
            controller.close()
        }

    @Test
    fun aThemeColourOverridesTheCatalogsTokenOnAGeneratedParameter() = runComposeUiTest {
        val controller = SduiTestController(listOf(registration()))
        controller.createSurface(button("""{"type":"color","value":"primary"}"""))
        controller.host
            .getSurface("test")!!
            .updateTheme(
                ThemeSpec(
                    mode = ThemeMode.LIGHT,
                    colors =
                        mapOf("primary" to ColorToken(light = "#FF112233", dark = "#FF112233")),
                )
            )
        setContent { SduiTestSurface(controller) }
        waitForIdle()
        assertEquals(emptyList(), controller.errors)
        val pixel = onRoot().captureToImage().toPixelMap().let { it[it.width / 2, it.height / 2] }
        assertEquals(Color(0xFF112233), pixel)
        controller.close()
    }
}
