package dev.fediim.anysdui.compose.foundation

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #1022: a component's own diagnostic is reported once per key when the pass is applied, not on
 * every composition.
 */
class OncePerKeyDiagnosticsTest {

    @Test
    fun theOptionCapAndTheSliderRangeAreReportedOnceAcrossRecompositions() {
        val diagnostics = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { synchronized(diagnostics) { diagnostics += it } }
        val options = buildJsonArray {
            repeat(MAX_CHOICE_OPTIONS + 1) {
                add(
                    buildJsonObject {
                        put("label", "o$it")
                        put("value", "v$it")
                    }
                )
            }
        }
        val tick = mutableStateOf(0)
        val scene =
            ImageComposeScene(400, 600, Density(1f), Dispatchers.Unconfined) {
                MaterialTheme {
                    // Read here, so both components compose again on every tick with unchanged
                    // keys.
                    val label = "t${tick.value}"
                    ChoicePicker(options = options, value = null, label = label)
                    Slider(value = JsonPrimitive(1f), max = 2f, min = 5f, label = label)
                }
            }
        try {
            scene.render(0)
            repeat(3) {
                tick.value++
                scene.render(16L * (it + 1))
            }
            val seen = synchronized(diagnostics) { diagnostics.toList() }
            assertEquals(1, seen.count { "ChoicePicker draws the first" in it }, "$seen")
            assertEquals(1, seen.count { "Slider range" in it }, "$seen")
        } finally {
            scene.close()
            SduiDiagnostics.handler = original
        }
    }
}
