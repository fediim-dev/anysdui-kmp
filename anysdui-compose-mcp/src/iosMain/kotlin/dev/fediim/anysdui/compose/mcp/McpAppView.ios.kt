package dev.fediim.anysdui.compose.mcp

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import kotlinx.serialization.json.JsonPrimitive
import platform.CoreGraphics.CGRectZero
import platform.WebKit.WKFrameInfo
import platform.WebKit.WKMediaCaptureType
import platform.WebKit.WKNavigationAction
import platform.WebKit.WKNavigationActionPolicy
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKPermissionDecision
import platform.WebKit.WKScriptMessage
import platform.WebKit.WKScriptMessageHandlerProtocol
import platform.WebKit.WKSecurityOrigin
import platform.WebKit.WKUIDelegateProtocol
import platform.WebKit.WKUserContentController
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWebsiteDataStore
import platform.darwin.NSObject

/** The name the proxy page posts to: `window.webkit.messageHandlers.mcp`. */
private const val HANDLER_NAME = "mcp"

/**
 * Draws the app in a `WKWebView` with a non-persistent data store.
 *
 * The page posts to one script message handler, and the host answers through `evaluateJavaScript`
 * with a JSON string literal, never with text spliced into code. The handler accepts a message only
 * from the main frame: the app runs in a sandboxed iframe of the proxy page and can see the
 * handler, so a message from any other frame is dropped. Navigation after the first load is
 * cancelled, and a media capture request is denied.
 */
@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun McpAppView(
    sandbox: McpSandbox,
    bridge: McpBridge,
    title: String?,
    modifier: Modifier,
) {
    val state = remember { IosSandbox(sandbox, bridge, title) }
    UIKitView(
        factory = { state.webView },
        modifier = modifier,
        update = { state.reload(sandbox, bridge, title) },
        onRelease = { state.destroy() },
    )
}

@OptIn(ExperimentalForeignApi::class)
private class IosSandbox(
    private var sandbox: McpSandbox,
    private var bridge: McpBridge,
    private var title: String?,
) : NSObject(), WKScriptMessageHandlerProtocol, WKNavigationDelegateProtocol, WKUIDelegateProtocol {
    val webView: WKWebView
    private var proxyReady = false
    private var resourceSent = false
    private var firstLoadStarted = false
    private var destroyed = false

    init {
        val configuration = WKWebViewConfiguration()
        configuration.websiteDataStore = WKWebsiteDataStore.nonPersistentDataStore()
        configuration.userContentController.addScriptMessageHandler(this, HANDLER_NAME)
        webView = WKWebView(frame = CGRectZero.readValue(), configuration = configuration)
        webView.navigationDelegate = this
        webView.UIDelegate = this
        bridge.send = { post(it) }
        webView.loadHTMLString(SANDBOX_PROXY_HTML, baseURL = null)
    }

    override fun userContentController(
        userContentController: WKUserContentController,
        didReceiveScriptMessage: WKScriptMessage,
    ) {
        if (destroyed || !didReceiveScriptMessage.frameInfo.mainFrame) return
        val text = didReceiveScriptMessage.body as? String ?: return
        if (text == PROXY_READY_MESSAGE) {
            proxyReady = true
            if (!resourceSent) sendResource()
        } else {
            bridge.onMessage(text)?.let { post(it) }
        }
    }

    override fun webView(
        webView: WKWebView,
        decidePolicyForNavigationAction: WKNavigationAction,
        decisionHandler: (WKNavigationActionPolicy) -> Unit,
    ) {
        val target = decidePolicyForNavigationAction.targetFrame
        val scheme = decidePolicyForNavigationAction.request.URL?.scheme
        val allowed =
            if (target != null && !target.mainFrame) scheme == "about"
            else if (!firstLoadStarted) true.also { firstLoadStarted = true } else false
        decisionHandler(
            if (allowed) WKNavigationActionPolicy.WKNavigationActionPolicyAllow
            else WKNavigationActionPolicy.WKNavigationActionPolicyCancel
        )
    }

    override fun webView(
        webView: WKWebView,
        requestMediaCapturePermissionForOrigin: WKSecurityOrigin,
        initiatedByFrame: WKFrameInfo,
        type: WKMediaCaptureType,
        decisionHandler: (WKPermissionDecision) -> Unit,
    ) {
        decisionHandler(WKPermissionDecision.WKPermissionDecisionDeny)
    }

    private fun post(text: String) {
        if (destroyed) return
        webView.evaluateJavaScript("window.__mcpFromHost(${JsonPrimitive(text)})", null)
    }

    private fun sendResource() {
        resourceSent = true
        post(resourceReadyMessage(sandbox, title))
    }

    fun reload(newSandbox: McpSandbox, newBridge: McpBridge, newTitle: String?) {
        if (destroyed || (newSandbox === sandbox && newBridge === bridge)) return
        bridge.send = null
        sandbox = newSandbox
        bridge = newBridge
        title = newTitle
        bridge.send = { post(it) }
        if (proxyReady) sendResource()
    }

    fun destroy() {
        destroyed = true
        bridge.send = null
        webView.configuration.userContentController.removeScriptMessageHandlerForName(HANDLER_NAME)
        webView.navigationDelegate = null
        webView.UIDelegate = null
        webView.stopLoading()
    }
}
