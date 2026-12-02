package dev.fediim.anysdui.compose.mcp

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal actual fun McpAppView(
    sandbox: McpSandbox,
    bridge: McpBridge,
    title: String?,
    modifier: Modifier,
) {
    McpAppPlaceholder("Desktop (JVM)", "no web view ships with this module", modifier)
}
