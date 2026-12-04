package dev.fediim.anysdui.compose.mcp

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Draws the web view of one app and connects it to [bridge].
 *
 * The view loads [SANDBOX_PROXY_HTML], answers the proxy's `sandbox-proxy-ready` with
 * `sandbox-resource-ready` carrying [sandbox], passes every string from the proxy to
 * [McpBridge.onMessage] and sends its non-null replies back, and sets [McpBridge.send] while it is
 * mounted. [title] is the frame's accessible name. A platform without a web view draws
 * [McpAppPlaceholder] and connects nothing.
 *
 * [Invariant] Only messages from the proxy frame reach the bridge: the web view pins the sender
 * (`event.source` on the web, the message port on Android, the main frame on iOS). A new [sandbox]
 * or [bridge] reloads the app through the same proxy.
 */
@Composable
internal expect fun McpAppView(
    sandbox: McpSandbox,
    bridge: McpBridge,
    title: String?,
    modifier: Modifier,
)

/**
 * Labelled stand-in drawn where a platform has no web view.
 *
 * [Invariant] Names both the platform and the reason, as CONSTRAINTS.md C1 requires: a blank box is
 * indistinguishable from an app that failed to load.
 */
@Composable
internal fun McpAppPlaceholder(platform: String, reason: String, modifier: Modifier = Modifier) {
    PlaceholderBox("MCP app unavailable on $platform: $reason", modifier)
}

/** Labelled stand-in for an app whose properties were refused; [reason] names the bound. */
@Composable
internal fun McpAppRefusal(reason: String, modifier: Modifier = Modifier) {
    PlaceholderBox("MCP app refused: $reason", modifier)
}

@Composable
private fun PlaceholderBox(message: String, modifier: Modifier) {
    Box(
        modifier =
            modifier
                .defaultMinSize(minHeight = 120.dp)
                .background(PlaceholderBackground)
                .semantics { contentDescription = message },
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = message,
            modifier = Modifier.padding(16.dp),
            style =
                TextStyle(
                    color = PlaceholderForeground,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                ),
        )
    }
}

private val PlaceholderBackground = Color(0xFF1F1F1F)
private val PlaceholderForeground = Color(0xFFE3E3E3)
