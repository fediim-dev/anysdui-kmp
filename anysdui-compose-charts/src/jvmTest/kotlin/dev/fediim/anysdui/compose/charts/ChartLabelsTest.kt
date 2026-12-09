package dev.fediim.anysdui.compose.charts

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import com.patrykandpatrick.vico.compose.cartesian.data.ColumnCartesianLayerModel
import com.patrykandpatrick.vico.compose.cartesian.data.LineCartesianLayerModel
import com.patrykandpatrick.vico.compose.cartesian.marker.ColumnCartesianLayerMarkerTarget
import com.patrykandpatrick.vico.compose.cartesian.marker.LineCartesianLayerMarkerTarget
import com.patrykandpatrick.vico.compose.common.AdditionScope
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.LegendItem
import com.patrykandpatrick.vico.compose.common.component.ShapeComponent
import com.patrykandpatrick.vico.compose.common.component.TextComponent
import com.patrykandpatrick.vico.compose.common.data.MutableExtraStore
import kotlin.test.Test
import kotlin.test.assertEquals

/** #1153: the marker and legend text do not depend on the platform's `Double.toString`. */
class ChartLabelsTest {

    private fun lineTarget(vararg ys: Double) =
        object : LineCartesianLayerMarkerTarget {
            override val x = 0.0
            override val canvasX = 0f
            override val points = ys.map {
                LineCartesianLayerMarkerTarget.Point(
                    LineCartesianLayerModel.Entry(0, it),
                    0f,
                    Color.Red,
                )
            }
        }

    private fun columnTarget(vararg ys: Double) =
        object : ColumnCartesianLayerMarkerTarget {
            override val x = 0.0
            override val canvasX = 0f
            override val columns = ys.map {
                ColumnCartesianLayerMarkerTarget.Column(
                    ColumnCartesianLayerModel.Entry(0, it),
                    0f,
                    Color.Red,
                )
            }
        }

    @Test
    fun theMarkerLabelOfALineTargetFormatsEachYWithTheAxisLabel() {
        assertEquals("10, 0, 1.5", markerLabel(listOf(lineTarget(10.0, 0.0, 1.5))).toString())
    }

    @Test
    fun theMarkerLabelOfAColumnTargetFormatsEachYWithTheAxisLabel() {
        assertEquals("10", markerLabel(listOf(columnTarget(10.0))).toString())
        assertEquals("0", markerLabel(listOf(columnTarget(0.0))).toString())
        assertEquals("-2.25", markerLabel(listOf(columnTarget(-2.25))).toString())
    }

    @OptIn(InternalComposeUiApi::class)
    @Test
    fun aThemeWithoutColoursGivesTheLegendOneGreyInsteadOfDividingByZero() {
        // Vico's components create a Paint; outside a Compose scene, Compose 1.13 has no
        // graphics implementation until one is registered.
        registerSkikoComposeImplementation()
        val items = mutableListOf<LegendItem>()
        legendItems(listOf("a", "b"), emptyList(), TextComponent())
            .invoke(AdditionScope { items += it }, MutableExtraStore())
        assertEquals(listOf("a", "b"), items.map { it.label.toString() })
        assertEquals(
            listOf(Fill(Color.Gray).color, Fill(Color.Gray).color),
            items.map { (it.icon as ShapeComponent).fill.color },
        )
    }
}
