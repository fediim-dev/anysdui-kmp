package dev.fediim.anysdui.compose.mcp

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import kotlinx.browser.document
import kotlinx.browser.window
import org.w3c.dom.Element
import org.w3c.dom.HTMLIFrameElement
import org.w3c.dom.MessageEvent
import org.w3c.dom.events.Event

/**
 * Hosts the sandbox proxy as an absolutely positioned DOM iframe over the Compose canvas, as the 3D
 * module hosts its canvas, and removes it on disposal.
 *
 * [Anti-Pattern] Do not place this inside scroll containers expecting native CSS clipping: the
 * iframe sits above the Skiko canvas in DOM stacking order.
 */
@Composable
internal actual fun McpAppView(
    sandbox: McpSandbox,
    bridge: McpBridge,
    title: String?,
    modifier: Modifier,
) {
    val density = LocalDensity.current.density
    var mount by remember { mutableStateOf<McpSandboxMount?>(null) }
    val current = rememberUpdatedState(Triple(sandbox, bridge, title))
    DisposableEffect(Unit) {
        val (initialSandbox, initialBridge, initialTitle) = current.value
        val created =
            mountMcpSandbox(
                initialSandbox,
                initialBridge,
                document.body ?: return@DisposableEffect onDispose {},
                initialTitle,
            )
        mount = created
        onDispose {
            created.dispose()
            mount = null
        }
    }
    DisposableEffect(mount, sandbox, bridge, title) {
        mount?.reload(sandbox, bridge, title)
        onDispose {}
    }
    Box(
        modifier =
            modifier.onGloballyPositioned { coordinates ->
                val bounds = coordinates.boundsInWindow()
                mount?.place(
                    bounds.left / density.toDouble(),
                    bounds.top / density.toDouble(),
                    bounds.width / density.toDouble(),
                    bounds.height / density.toDouble(),
                )
            }
    )
}

/** Handle on one mounted sandbox; see [mountMcpSandbox]. */
internal class McpSandboxMount
internal constructor(
    private val outer: HTMLIFrameElement,
    private val listener: (Event) -> Unit,
    private val onReload: (McpSandbox, McpBridge, String?) -> Unit,
    private val onDispose: () -> Unit,
) {
    private var disposed = false

    /** Positions the iframe at the given CSS pixel rectangle of the page. */
    fun place(left: Double, top: Double, width: Double, height: Double) {
        if (disposed) return
        outer.style.setProperty("left", "${left}px")
        outer.style.setProperty("top", "${top}px")
        outer.style.setProperty("width", "${width}px")
        outer.style.setProperty("height", "${height}px")
    }

    /**
     * Loads another app through the same proxy (spec §3.3.D): [sandbox] is sent as a fresh
     * `sandbox-resource-ready`, and [bridge] replaces the old one. Does nothing for the sandbox and
     * bridge already loaded.
     */
    fun reload(sandbox: McpSandbox, bridge: McpBridge, title: String?) {
        if (!disposed) onReload(sandbox, bridge, title)
    }

    /** Removes the listener and both iframes; the mount is unusable afterwards. */
    fun dispose() {
        if (disposed) return
        disposed = true
        window.removeEventListener("message", listener)
        onDispose()
        outer.parentElement?.removeChild(outer)
    }
}

/**
 * Mounts the sandbox proxy as an iframe in [parent] and connects it to [bridge].
 *
 * The proxy is an `srcdoc` iframe ([SANDBOX_PROXY_HTML]); it creates the inner `allow-scripts`
 * iframe itself. On its `sandbox-proxy-ready` the mount sends `sandbox-resource-ready` once, then
 * passes each string from the proxy to [McpBridge.onMessage] and posts the replies back; the
 * bridge's own notifications go out through [McpBridge.send].
 *
 * [Invariant] A message is read only when `event.source` is the proxy's window, and only when its
 * data is a string; every other message on the page is ignored. [Invariant] The proxy's ready
 * message is acted on once per loaded app, so an app that repeats that text cannot make the host
 * resend its HTML.
 */
internal fun mountMcpSandbox(
    sandbox: McpSandbox,
    bridge: McpBridge,
    parent: Element,
    title: String? = null,
): McpSandboxMount {
    val outer = document.createElement("iframe") as HTMLIFrameElement
    outer.setAttribute("srcdoc", SANDBOX_PROXY_HTML)
    // The proxy is trusted code, but it gets an opaque origin too, so nothing in it can reach the
    // host page even if the inner frame escaped.
    outer.setAttribute("sandbox", "allow-scripts")
    // A feature the inner frame is granted must also be delegated by the proxy frame.
    outer.setAttribute("allow", sandbox.allow)
    if (!title.isNullOrEmpty()) outer.setAttribute("title", title)
    outer.style.setProperty("position", "absolute")
    outer.style.setProperty("z-index", "10")
    outer.style.setProperty("border", "0")

    var currentSandbox = sandbox
    var currentBridge = bridge
    var currentTitle = title
    var proxyReady = false
    var resourceSent = false

    fun post(text: String) {
        outer.contentWindow?.postMessage(text.toJsString(), "*")
    }

    fun sendResource() {
        resourceSent = true
        post(resourceReadyMessage(currentSandbox, currentTitle))
    }

    fun connect(newBridge: McpBridge) {
        currentBridge.send = null
        currentBridge = newBridge
        newBridge.send = ::post
    }

    val listener: (Event) -> Unit = { event ->
        val message = event as? MessageEvent
        val text = (message?.data as? JsString)?.toString()
        if (message != null && text != null && message.source === outer.contentWindow) {
            if (text == PROXY_READY_MESSAGE) {
                proxyReady = true
                if (!resourceSent) sendResource()
            } else {
                currentBridge.onMessage(text)?.let(::post)
            }
        }
    }
    window.addEventListener("message", listener)
    bridge.send = ::post
    parent.appendChild(outer)

    return McpSandboxMount(
        outer,
        listener,
        onReload = { newSandbox, newBridge, newTitle ->
            if (newSandbox !== currentSandbox || newBridge !== currentBridge) {
                currentSandbox = newSandbox
                currentTitle = newTitle
                connect(newBridge)
                if (proxyReady) sendResource()
            }
        },
        onDispose = { currentBridge.send = null },
    )
}
