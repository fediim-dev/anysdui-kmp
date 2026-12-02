package dev.fediim.anysdui.compose.threed

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import kotlinx.browser.document
import org.w3c.dom.HTMLCanvasElement

/**
 * Hosts an absolutely positioned HTML `<canvas>` element in the DOM over the Compose canvas.
 *
 * [Invariant] Creates exactly one canvas element per composition, attaches it to `document.body`,
 * synchronizes CSS coordinates and backing buffer resolution on layout changes, and removes the
 * canvas upon disposal to guarantee zero DOM leaks. [Anti-Pattern] Do not place this inside scroll
 * containers expecting native CSS clipping: the HTML element sits above the Skiko WebGL canvas in
 * DOM stacking order.
 */
@Composable
internal fun WebElementView(
    canvasId: String,
    modifier: Modifier = Modifier,
    onCanvasReady: (canvas: HTMLCanvasElement) -> Unit = {},
    onResize: (width: Int, height: Int) -> Unit = { _, _ -> },
    onTeardown: () -> Unit = {},
) {
    val density = LocalDensity.current.density

    val canvas =
        remember(canvasId) {
            val element = document.createElement("canvas") as HTMLCanvasElement
            element.id = canvasId
            element.setAttribute("class", "model3d-canvas")
            element.style.setProperty("position", "absolute")
            element.style.setProperty("z-index", "10")
            element.style.setProperty("pointer-events", "auto")
            document.body?.appendChild(element)
            onCanvasReady(element)
            element
        }

    Box(
        modifier =
            modifier.onGloballyPositioned { coordinates ->
                val bounds = coordinates.boundsInWindow()
                val leftCss = bounds.left / density
                val topCss = bounds.top / density
                val widthCss = bounds.width / density
                val heightCss = bounds.height / density

                canvas.style.setProperty("left", "${leftCss}px")
                canvas.style.setProperty("top", "${topCss}px")
                canvas.style.setProperty("width", "${widthCss}px")
                canvas.style.setProperty("height", "${heightCss}px")

                val physWidth = bounds.width.toInt().coerceAtLeast(1)
                val physHeight = bounds.height.toInt().coerceAtLeast(1)
                if (canvas.width != physWidth || canvas.height != physHeight) {
                    canvas.width = physWidth
                    canvas.height = physHeight
                    onResize(physWidth, physHeight)
                }
            }
    )

    DisposableEffect(canvasId) {
        onDispose {
            onTeardown()
            canvas.parentElement?.removeChild(canvas)
        }
    }
}
