package dev.fediim.anysdui.compose.threed

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal actual fun PlatformModelViewport(spec: ModelViewportSpec, modifier: Modifier) {
    SceneViewModelViewport(spec, modifier, platform = "Android")
}
