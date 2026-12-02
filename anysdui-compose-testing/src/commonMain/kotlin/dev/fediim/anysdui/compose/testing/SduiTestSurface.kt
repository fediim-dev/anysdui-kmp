package dev.fediim.anysdui.compose.testing

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.runtime.SduiSurface

/**
 * Draws the surface of [controller]; in a test, call it from `setContent` of `runComposeUiTest`.
 *
 * [onRenderError] is called in composition, with the id of the component and the error, when a
 * component fails to render: a decode failure, a reference cycle, or a depth or budget limit. The
 * default throws an `AssertionError` naming the component and carrying the error as its cause,
 * which fails the test. [Invariant] An unknown component or a missing required property never
 * reaches it: the LENIENT host replaces such a component at ingress, so assert that
 * [SduiTestController.errors] is empty. [Anti-Pattern] A [onRenderError] that returns draws nothing
 * in place of the failed component.
 */
@Composable
fun SduiTestSurface(
    controller: SduiTestController,
    onRenderError: (componentId: String, error: Throwable) -> Unit = ::failOnRenderError,
) {
    SduiSurface(
        host = controller.host,
        surfaceId = controller.surfaceId,
        renderer = checkNotNull(controller.host.registeredRenderer),
        errorComponent = { node, error -> onRenderError(node.id, error) },
    )
}

private fun failOnRenderError(componentId: String, error: Throwable): Nothing =
    throw AssertionError("Render error in component '$componentId': ${error.message}", error)
