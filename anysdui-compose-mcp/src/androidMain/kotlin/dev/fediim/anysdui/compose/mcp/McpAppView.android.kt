package dev.fediim.anysdui.compose.mcp

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayInputStream

/** The origin the proxy page is loaded with, and the only origin its port is posted to. */
private const val PROXY_ORIGIN = "https://anysdui-mcp.invalid"

/**
 * Draws the app in an `android.webkit.WebView`.
 *
 * The bridge is a `WebMessageChannel` port posted to [PROXY_ORIGIN] only; there is no
 * `addJavascriptInterface`, so the app, which runs in a sandboxed iframe of the proxy page, has no
 * object of the host to call. File, content, DOM storage, geolocation and extra windows are off;
 * navigation is blocked, a permission request is denied, and a request to a host outside the `csp`
 * domains is refused.
 *
 * [Anti-Pattern] Android's request interception does not see WebSockets; `connect-src` in the
 * page's CSP covers them.
 */
@Composable
internal actual fun McpAppView(
    sandbox: McpSandbox,
    bridge: McpBridge,
    title: String?,
    modifier: Modifier,
) {
    AndroidView(
        factory = { context -> AndroidSandbox(context, sandbox, bridge, title).webView },
        modifier = modifier,
        update = { view -> (view.tag as AndroidSandbox).reload(sandbox, bridge, title) },
        onRelease = { view -> (view.tag as AndroidSandbox).destroy() },
    )
}

@SuppressLint("SetJavaScriptEnabled")
private class AndroidSandbox(
    context: Context,
    private var sandbox: McpSandbox,
    private var bridge: McpBridge,
    private var title: String?,
) {
    val webView = WebView(context)
    private var hostPort: WebMessagePort? = null
    private var proxyReady = false
    private var resourceSent = false
    private var destroyed = false

    init {
        webView.tag = this
        with(webView.settings) {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
            setGeolocationEnabled(false)
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            mediaPlaybackRequiresUserGesture = true
        }
        webView.webChromeClient =
            object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) = request.deny()

                override fun onGeolocationPermissionsShowPrompt(
                    origin: String,
                    callback: GeolocationPermissions.Callback,
                ) = callback.invoke(origin, false, false)

                override fun onCreateWindow(
                    view: WebView,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: android.os.Message,
                ): Boolean = false
            }
        webView.webViewClient =
            object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest,
                ): Boolean = true

                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest,
                ): WebResourceResponse? =
                    if (isAllowed(request.url)) null
                    else
                        WebResourceResponse(
                            "text/plain",
                            "utf-8",
                            403,
                            "Blocked",
                            emptyMap(),
                            ByteArrayInputStream(ByteArray(0)),
                        )

                override fun onPageFinished(view: WebView, url: String?) {
                    if (hostPort == null && !destroyed) connect(view)
                }
            }
        connectBridge()
        webView.loadDataWithBaseURL(
            "$PROXY_ORIGIN/",
            SANDBOX_PROXY_HTML,
            "text/html",
            "utf-8",
            null,
        )
    }

    private fun isAllowed(url: Uri): Boolean {
        val scheme = url.scheme ?: return false
        if (scheme == "data" || scheme == "about" || scheme == "blob") return true
        val host = url.host ?: return false
        if (scheme != "https") return false
        return sandbox.domains.any { domain ->
            val bare = domain.substringBefore(':')
            if (bare.startsWith("*.")) host.endsWith(bare.removePrefix("*")) else host == bare
        }
    }

    private fun connect(view: WebView) {
        val ports = view.createWebMessageChannel()
        val mine = ports[0]
        mine.setWebMessageCallback(
            object : WebMessagePort.WebMessageCallback() {
                override fun onMessage(port: WebMessagePort, message: WebMessage) {
                    if (destroyed) return
                    val text = message.data ?: return
                    if (text == PROXY_READY_MESSAGE) {
                        proxyReady = true
                        if (!resourceSent) sendResource()
                    } else {
                        bridge.onMessage(text)?.let { post(it) }
                    }
                }
            }
        )
        hostPort = mine
        view.postWebMessage(WebMessage("mcp-port", arrayOf(ports[1])), Uri.parse(PROXY_ORIGIN))
    }

    private fun connectBridge() {
        bridge.send = { post(it) }
    }

    private fun post(text: String) {
        hostPort?.postMessage(WebMessage(text))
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
        connectBridge()
        if (proxyReady) sendResource()
    }

    fun destroy() {
        destroyed = true
        bridge.send = null
        hostPort?.close()
        hostPort = null
        webView.destroy()
    }
}
