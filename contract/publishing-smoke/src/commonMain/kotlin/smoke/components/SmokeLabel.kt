package smoke.components

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import dev.fediim.anysdui.annotations.SduiComponent

/**
 * Minimal component that makes the published `anysdui-processor` generate a renderer in a consumer
 * build.
 */
@SduiComponent
@Composable
fun SmokeLabel(text: String) {
    BasicText(text)
}
