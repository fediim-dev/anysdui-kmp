package dev.fediim.anysdui.compose.charts

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarkerController
import dev.fediim.anysdui.compose.charts.anysdui.generated.ComposeChartsRenderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** #1153: a tap selects on line, bar and pie; a data update never does; a sparkline is inert. */
@OptIn(ExperimentalTestApi::class)
class ChartsInteractionTest {

    private fun controller(): SduiTestController {
        val catalog =
            listOf(
                    File("../contract/catalogs/compose-charts-catalog.json"),
                    File("contract/catalogs/compose-charts-catalog.json"),
                )
                .first { it.exists() }
                .readText()
        return SduiTestController(
            listOf(
                CatalogRegistration(ComposeChartsRenderer, CatalogValidator.fromJsonString(catalog))
            )
        )
    }

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private val data =
        json(
            """{"d":{"labels":["a","b","c"],"title":"Bound title","v":[3,1,2],"series":[{"name":"s","values":[3,1,2]}],"slices":[{"label":"x","value":3},{"label":"y","value":1}]}}"""
        )

    private fun chart(type: String, props: String, label: String = "\"Chart\""): JsonObject =
        json(
            """{"id":"root","component":"$type","label":$label,$props,"modifier":[{"type":"size","width":300,"height":200}]}"""
        )

    private val line =
        """"series":{"@path":"/d/series"},"xLabels":{"@path":"/d/labels"},"onPointSelected":{"event":{"name":"point_selected"}}"""
    private val bar =
        """"series":{"@path":"/d/series"},"categories":{"@path":"/d/labels"},"onBarSelected":{"event":{"name":"bar_selected"}}"""
    private val pie =
        """"slices":{"@path":"/d/slices"},"donut":true,"onSliceSelected":{"event":{"name":"slice_selected"}}"""
    private val spark = """"values":{"@path":"/d/v"}"""

    private fun ComposeUiTest.show(controller: SduiTestController, component: JsonObject) {
        controller.createSurface(listOf(component), data)
        setContent { SduiTestSurface(controller) }
        waitForIdle()
        assertEquals(emptyList(), controller.errors)
    }

    private fun SemanticsNodeInteraction.tap() {
        // Vico takes its layer bounds from the first draw; interactions before it find no target.
        captureToImage()
        performTouchInput { click(center) }
    }

    @Test
    fun everyComponentExposesItsLiteralLabelAndABoundOne() {
        for ((type, props) in
            listOf(
                "LineChart" to line,
                "BarChart" to bar,
                "PieChart" to pie,
                "Sparkline" to spark,
            )) {
            runComposeUiTest {
                val controller = controller()
                show(controller, chart(type, props, "\"Literal $type\""))
                onNodeWithContentDescription("Literal $type").assertExists()
                controller.close()
            }
            runComposeUiTest {
                val controller = controller()
                show(controller, chart(type, props, """{"@path":"/d/title"}"""))
                onNodeWithContentDescription("Bound title").assertExists()
                controller.close()
            }
        }
    }

    @Test
    fun aTapOnALineChartSendsOneActionFromTheRoot() = runComposeUiTest {
        val controller = controller()
        show(controller, chart("LineChart", line))
        onNodeWithContentDescription("Chart").tap()
        waitForIdle()
        val action = controller.actions.single()
        assertEquals("point_selected", action.name)
        assertEquals("root", action.sourceComponentId)
        controller.close()
    }

    @Test
    fun aSecondTapOnTheSamePointTogglesOffAndSendsNothing() = runComposeUiTest {
        val controller = controller()
        show(controller, chart("BarChart", bar))
        val node = onNodeWithContentDescription("Chart")
        node.tap()
        waitForIdle()
        assertEquals(listOf("bar_selected"), controller.actions.map { it.name })

        node.tap()
        waitForIdle()
        assertEquals(1, controller.actions.size)
        controller.close()
    }

    @Test
    fun aDataUpdateAfterASelectionSendsNothing() = runComposeUiTest {
        val controller = controller()
        show(controller, chart("LineChart", line))
        onNodeWithContentDescription("Chart").tap()
        waitForIdle()
        assertEquals(1, controller.actions.size)

        controller.updateDataModel(
            "/d/series",
            Json.parseToJsonElement("""[{"name":"s","values":[9,8,7,6]}]"""),
        )
        waitForIdle()
        assertEquals(1, controller.actions.size)
        controller.close()
    }

    @Test
    fun theControllerKeepsTheMarkerOnItsXValue() {
        assertEquals(
            CartesianMarkerController.Lock.X,
            SelectOnTapMarkerController {}.lock,
        )
    }

    @Test
    fun aPieSendsOneActionOnEveryTap() = runComposeUiTest {
        val controller = controller()
        show(controller, chart("PieChart", pie))
        val node = onNodeWithContentDescription("Chart")
        node.tap()
        waitForIdle()
        assertEquals(1, controller.actions.size)
        assertEquals("slice_selected", controller.actions.single().name)
        node.tap()
        waitForIdle()
        assertEquals(2, controller.actions.size)
        controller.close()
    }

    @Test
    fun aSparklineSendsNoAction() = runComposeUiTest {
        val controller = controller()
        show(controller, chart("Sparkline", spark))
        onNodeWithContentDescription("Chart").tap()
        waitForIdle()
        assertEquals(emptyList(), controller.actions)
        controller.close()
    }
}
